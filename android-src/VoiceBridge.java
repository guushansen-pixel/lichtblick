package __PACKAGE__;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

/**
 * Sprach-Bruecke fuer den Sprechmodus, aus der Web-App erreichbar als
 * window.LbVoice. Kopie von sorgen-kompass\android-src\VoiceBridge.java
 * (dort entstanden und am Pixel erprobt); Aenderungen in beiden Apps
 * nachziehen. Unterschiede: Rueckruf window.lbSpeech, eigene Request-Codes
 * (LichtBridge belegt 4861-4863) und keepAwake fuer den Bildschirm.
 *
 * Warum nativ: Im Android-WebView fehlen sowohl window.speechSynthesis als
 * auch die Spracherkennung (webkitSpeechRecognition).
 *
 * Vorlesen: speak(text, id) / stopSpeaking(). Ende ueber
 *   window.lbSpeech(id, 'spoken'|'error', ''). speak liefert false, solange die
 *   Stimme noch startet; die Web-App versucht es dann kurz darauf erneut.
 *   voices() listet die deutschen Stimmen (JSON), setVoice(name, rate, pitch)
 *   waehlt eine. Ohne Wahl nimmt die Bruecke die beste installierte Stimme
 *   (Qualitaet, offline bevorzugt) statt der Standardstimme des Geraets.
 *
 * Zuhoeren: listen(id, prompt). Seit v1.1 ueber SpeechRecognizer direkt, ohne
 *   Google-Dialog: kein Fenster, Zwischenergebnisse kommen live als
 *   lbSpeech(id, 'partial', text), das Ende als lbSpeech(id, 'heard'|'none'|
 *   'unavailable', text, alternativen[]). Ein Aufruf hoert EIN Stueck (bis zur
 *   naechsten Pause); laengere Antworten setzt die Web-App aus mehreren
 *   Stuecken zusammen. Braucht RECORD_AUDIO. Verweigert der Nutzer das oder
 *   fehlt der Dienst, faellt die Bruecke auf den alten Google-Dialog
 *   (RecognizerIntent, braucht keine Berechtigung) zurueck.
 *
 * Unbedenklich, weil der WebView nur das eigene gebuendelte Asset laedt.
 * Quelle liegt in lichtblick\android-src, build.ps1 kopiert sie mit dem
 * echten Paketnamen ins generierte Projekt.
 */
public class VoiceBridge {
    static final int REQ_SPEECH = 4871;
    static final int REQ_MIC = 4872;

    private final Activity activity;
    private final WebView webView;
    private TextToSpeech tts = null;
    /** Eingebaute Stimme (ThorstenVoice.java); "thorsten" oder "" (automatisch) waehlen sie. */
    private ThorstenVoice thorsten = null;
    /** Eingebaute Spracherkennung (KrokoListener.java); Standard in Lichtblick, Google waehlbar (setRecognizer). */
    private KrokoListener kroko = null;
    private volatile boolean useKroko = false;
    private volatile boolean ttsReady = false;
    private String wantVoice = "";
    private float wantRate = 1.0f, wantPitch = 1.0f;

    private SpeechRecognizer rec = null;
    private int listenId = 0;
    private String pendingPrompt = null;
    private int pendingId = 0;
    private boolean micDenied = false;
    private String lastPartial = "";
    private boolean cueNext = false;
    private ToneGenerator tone = null;

    VoiceBridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
        activity.runOnUiThread(this::initTts);
        if (KrokoListener.installed(activity)) kroko = new KrokoListener(activity, (id, kind, text) -> emit(id, kind, text, null));
        if (ThorstenVoice.installed(activity)) {
            thorsten = new ThorstenVoice(activity, (id, kind) -> emit(id, kind, "", null));
            // kein Vorladen: Sprache ist in Lichtblick optional, Thorsten laedt beim ersten Satz (~0,5 s)
        }
    }

    /** Erkennung waehlen: "kroko" (eingebaut, offline) oder "google". */
    @JavascriptInterface
    public void setRecognizer(String which) {
        useKroko = "kroko".equals(which) && kroko != null;
        if (useKroko) kroko.warmUp();
    }

    @JavascriptInterface
    public boolean krokoAvailable() { return kroko != null; }

    private boolean useThorsten() { return thorsten != null && (wantVoice.isEmpty() || "thorsten".equals(wantVoice)); }

    private void emit(int id, String kind, String text, JSONArray alts) {
        final String call = "window.lbSpeech && window.lbSpeech(" + id + ",'" + kind + "',"
                + JSONObject.quote(text == null ? "" : text) + "," + (alts == null ? "[]" : alts.toString()) + ")";
        webView.post(() -> webView.evaluateJavascript(call, null));
    }

    // ---- Vorlesen -----------------------------------------------------

    private void initTts() {
        if (tts != null) return;
        tts = new TextToSpeech(activity, status -> {
            if (status != TextToSpeech.SUCCESS || tts == null) return;
            int r = tts.setLanguage(Locale.GERMANY);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) return;
            tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) { }
                @Override public void onDone(String utteranceId) { ttsEvent(utteranceId, "spoken"); }
                @SuppressWarnings("deprecation")
                @Override public void onError(String utteranceId) { ttsEvent(utteranceId, "error"); }
                @Override public void onError(String utteranceId, int errorCode) { ttsEvent(utteranceId, "error"); }
            });
            applyVoice();
            ttsReady = true;
        });
    }

    private static boolean usable(Voice v) {
        if (v == null || v.getLocale() == null || !"de".equals(v.getLocale().getLanguage())) return false;
        Set<String> f = v.getFeatures();
        return f == null || !f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
    }

    /** Beste deutsche Stimme: hoechste Qualitaet, offline vor online, de-DE vor de-AT/CH. */
    private Voice bestVoice() {
        Voice best = null; int bestScore = Integer.MIN_VALUE;
        Set<Voice> all = null;
        try { all = tts.getVoices(); } catch (Exception e) { /* manche Engines werfen */ }
        if (all == null) return null;
        for (Voice v : all) {
            if (!usable(v)) continue;
            int s = v.getQuality() * 10 - v.getLatency();
            if (!v.isNetworkConnectionRequired()) s += 1000;
            if ("DE".equals(v.getLocale().getCountry())) s += 500;
            if (s > bestScore) { bestScore = s; best = v; }
        }
        return best;
    }

    private void applyVoice() {
        if (tts == null) return;
        Voice pick = null;
        try {
            if (wantVoice.length() > 0 && tts.getVoices() != null)
                for (Voice v : tts.getVoices()) if (wantVoice.equals(v.getName()) && usable(v)) { pick = v; break; }
        } catch (Exception e) { /* egal, dann automatisch */ }
        if (pick == null) pick = bestVoice();
        if (pick != null) tts.setVoice(pick);
        tts.setSpeechRate(wantRate);
        tts.setPitch(wantPitch);
    }

    private void ttsEvent(String utteranceId, String kind) {
        try { emit(Integer.parseInt(utteranceId), kind, "", null); } catch (Exception e) { /* fremde Kennung */ }
    }

    @JavascriptInterface
    public boolean ttsReady() { return ttsReady; }

    @JavascriptInterface
    public boolean speak(final String text, final int id) {
        if (useThorsten()) {
            if (tts != null) activity.runOnUiThread(() -> { if (tts != null) tts.stop(); });
            thorsten.speak(id, text, wantRate);
            return true;
        }
        if (tts == null || !ttsReady) {
            activity.runOnUiThread(this::initTts);
            return false;
        }
        activity.runOnUiThread(() -> {
            if (tts == null) return;
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(id));
        });
        return true;
    }

    @JavascriptInterface
    public void stopSpeaking() {
        if (thorsten != null) thorsten.stop();
        activity.runOnUiThread(() -> { if (tts != null) tts.stop(); });
    }

    /** Deutsche Stimmen als JSON: [{name, quality, net, cur}], leer solange die Stimme startet. */
    @JavascriptInterface
    public String voices() {
        JSONArray a = new JSONArray();
        if (thorsten != null) {
            try {
                JSONObject o = new JSONObject();
                o.put("name", "thorsten"); o.put("loc", "de-DE"); o.put("quality", 500); o.put("net", false);
                o.put("cur", useThorsten());
                a.put(o);
            } catch (Exception ignored) { }
        }
        if (tts == null || !ttsReady) return a.toString();
        try {
            Voice cur = tts.getVoice();
            for (Voice v : tts.getVoices()) {
                if (!usable(v)) continue;
                JSONObject o = new JSONObject();
                o.put("name", v.getName());
                o.put("loc", v.getLocale().toLanguageTag());
                o.put("quality", v.getQuality());
                o.put("net", v.isNetworkConnectionRequired());
                o.put("cur", cur != null && cur.getName().equals(v.getName()));
                a.put(o);
            }
        } catch (Exception e) { /* leer zurueck */ }
        return a.toString();
    }

    /** name "" = automatisch die beste. rate/pitch 1.0 = normal. */
    @JavascriptInterface
    public void setVoice(final String name, final float rate, final float pitch) {
        wantVoice = name == null ? "" : name;
        wantRate = rate > 0.3f && rate < 3f ? rate : 1f;
        wantPitch = pitch > 0.3f && pitch < 3f ? pitch : 1f;
        activity.runOnUiThread(this::applyVoice);
    }

    /** Bildschirm waehrend des Sprechmodus anlassen (sonst pausiert der WebView). */
    @JavascriptInterface
    public void keepAwake(final boolean on) {
        activity.runOnUiThread(() -> {
            if (on) activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    // ---- Zuhoeren -----------------------------------------------------

    private boolean hasMic() {
        return Build.VERSION.SDK_INT < 23
                || activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @JavascriptInterface
    public boolean micReady() { return hasMic(); }

    @JavascriptInterface
    public void listen(final int id, final String prompt) {
        activity.runOnUiThread(() -> {
            listenId = id;
            if (useKroko && hasMic()) { startKroko(id); return; }
            if (useKroko && !micDenied && Build.VERSION.SDK_INT >= 23) {
                pendingId = id; pendingPrompt = prompt == null ? "" : prompt;
                activity.requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, REQ_MIC);
                return;
            }
            boolean service = SpeechRecognizer.isRecognitionAvailable(activity);
            if (service && hasMic()) { startRecognizer(id); return; }
            if (service && !micDenied && Build.VERSION.SDK_INT >= 23) {
                pendingId = id; pendingPrompt = prompt == null ? "" : prompt;
                activity.requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, REQ_MIC);
                return;
            }
            startDialog(id, prompt);
        });
    }

    /** Wie listen, mit cue=true kommt ein kurzer Ton, sobald das Mikrofon bereit ist. */
    @JavascriptInterface
    public void listenWith(final int id, final String prompt, final boolean cue) {
        cueNext = cue;
        listen(id, prompt);
    }

    private void playCue() {
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 90);
        } catch (Exception e) { /* ohne Ton weiter */ }
    }

    private void startKroko(final int id) {
        final boolean cue = cueNext;
        cueNext = false;
        kroko.listen(id, cue ? this::playCue : null);
    }

    @JavascriptInterface
    public void stopListening() {
        if (kroko != null) kroko.stop();
        activity.runOnUiThread(() -> { if (rec != null) { try { rec.cancel(); } catch (Exception e) { } } });
    }

    private void startRecognizer(final int id) {
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(activity);
            rec.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {
                    // Erst jetzt ist das Mikrofon offen. Vorher Gesprochenes geht verloren,
                    // deshalb Signal an die Web-App und auf Wunsch ein kurzer Ton.
                    if (cueNext) { cueNext = false; playCue(); }
                    emit(listenId, "ready", "", null);
                }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onEvent(int t, Bundle b) { }
                @Override public void onPartialResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r != null && !r.isEmpty() && r.get(0) != null && r.get(0).length() > 0) {
                        lastPartial = r.get(0);
                        emit(listenId, "partial", lastPartial, null);
                    }
                }
                @Override public void onResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    JSONArray alts = new JSONArray();
                    if (r != null) for (String s : r) if (s != null && s.length() > 0) alts.put(s);
                    String text = alts.length() > 0 ? alts.optString(0) : lastPartial;
                    emit(listenId, text.length() > 0 ? "heard" : "none", text, alts);
                }
                @Override public void onError(int err) {
                    if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { emit(listenId, "unavailable", "", null); return; }
                    // Bei einer Pause mitten im Satz liefert mancher Dienst NO_MATCH, obwohl
                    // es Zwischenergebnisse gab: die dann als Antwort nehmen.
                    if (lastPartial.length() > 0) { emit(listenId, "heard", lastPartial, null); return; }
                    emit(listenId, "none", "", null);
                }
            });
        }
        lastPartial = "";
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, activity.getPackageName());
        // Laengere Denkpausen erlauben, wo der Dienst es beachtet. Wo nicht, setzt
        // die Web-App die Stuecke zusammen.
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
        try {
            rec.startListening(i);
        } catch (Exception e) {
            emit(id, "none", "", null);
        }
    }

    /** Rueckfall: Google-Dialog, braucht keine Mikrofon-Berechtigung. */
    private void startDialog(int id, String prompt) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        if (prompt != null && prompt.length() > 0) i.putExtra(RecognizerIntent.EXTRA_PROMPT, prompt);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L);
        try {
            activity.startActivityForResult(i, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            emit(id, "unavailable", "", null);
        }
    }

    /** Aus MainActivity.onRequestPermissionsResult. */
    boolean onPermission(int requestCode, int[] grantResults) {
        if (requestCode != REQ_MIC) return false;
        boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!ok) micDenied = true;
        if (pendingPrompt != null) {
            int id = pendingId; String p = pendingPrompt; pendingPrompt = null;
            if (ok && useKroko) startKroko(id);
            else if (ok) startRecognizer(id); else startDialog(id, p);
        }
        return true;
    }

    /** Aus MainActivity.onActivityResult. */
    boolean onResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_SPEECH) return false;
        JSONArray alts = new JSONArray();
        if (resultCode == Activity.RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null) for (String s : r) if (s != null && s.length() > 0) alts.put(s);
        }
        String text = alts.length() > 0 ? alts.optString(0) : "";
        emit(listenId, text.length() > 0 ? "heard" : "none", text, alts);
        return true;
    }

    /** Aus MainActivity.onDestroy. */
    void shutdown() {
        ttsReady = false;
        if (tone != null) { try { tone.release(); } catch (Exception e) { } tone = null; }
        if (rec != null) { try { rec.destroy(); } catch (Exception e) { } rec = null; }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
    }
}
