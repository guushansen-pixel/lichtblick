package __PACKAGE__;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Native Bruecke fuer Lichtblick, aus der Web-App erreichbar als window.LbAndroid.
 * Zusammengesetzt aus sorgen-kompass (VoiceBridge), speed-reader (FileBridge),
 * einkaufsliste (Speichern unter) und breathe-well (Erinnerungen).
 *
 * listen(id, prompt): Spracheingabe des Systems (RecognizerIntent). Ergebnis
 *   ueber window.lbVoice(id, 'heard'|'none'|'unavailable', text). Keine
 *   Mikrofon-Berechtigung noetig, die hat der Sprachdienst.
 * pickFile(mime): System-Dateiauswahl (Foto des Tages: "image/*", Sicherung:
 *   alle Typen). Danach window.lbFileReady(); die Web-App holt Name, MIME-Typ und
 *   Inhalt (Base64) per takePickedName/takePickedMime/takePickedFile.
 * saveFile(name, text): Dialog "Speichern unter", danach window.lbFileSaved(ok).
 * copyText(text): Zwischenablage.
 * setReminders(...): zwei taegliche Erinnerungen (siehe ReminderScheduler).
 *   Fragt beim ersten Einschalten die Benachrichtigungs-Berechtigung an.
 * takeLaunchRound(): "m"/"e", wenn die App ueber eine Erinnerung geoeffnet
 *   wurde (Extra lb_round), sonst "". Laeuft die App schon, kommt der Hinweis
 *   ueber window.lbLaunch().
 *
 * Unbedenklich, weil der WebView nur das eigene gebuendelte Asset laedt.
 * Gelesen und geschrieben wird nativ ueber den ContentResolver, damit
 * setAllowContentAccess(false) im WebView unangetastet bleibt.
 */
public class LichtBridge {
    static final int REQ_SPEECH = 4861;
    static final int REQ_OPEN = 4862;
    static final int REQ_SAVE = 4863;
    static final String EXTRA_ROUND = "lb_round";
    private static final int MAX_BYTES = 30 * 1024 * 1024;

    private final Activity activity;
    private final WebView webView;
    private final Object lock = new Object();
    private int listenId = 0;
    private String pickedName = null, pickedMime = null, pickedB64 = null;
    private String pendingSave = null;
    private String launchRound = null;

    LichtBridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    private void js(final String call) {
        webView.post(() -> webView.evaluateJavascript(call, null));
    }

    // ---- Diktat ---------------------------------------------------------

    @JavascriptInterface
    public void listen(final int id, final String prompt) {
        activity.runOnUiThread(() -> {
            listenId = id;
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            if (prompt != null && prompt.length() > 0) i.putExtra(RecognizerIntent.EXTRA_PROMPT, prompt);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
            try {
                activity.startActivityForResult(i, REQ_SPEECH);
            } catch (ActivityNotFoundException e) {
                js("window.lbVoice && window.lbVoice(" + id + ",'unavailable','')");
            }
        });
    }

    // ---- Dateien --------------------------------------------------------

    @JavascriptInterface
    public void pickFile(final String mime) {
        activity.runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime == null || mime.isEmpty() ? "*/*" : mime);
            try {
                activity.startActivityForResult(i, REQ_OPEN);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(activity, "Keine Dateiauswahl verfuegbar", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @JavascriptInterface
    public String takePickedName() { synchronized (lock) { String s = pickedName; pickedName = null; return s == null ? "" : s; } }

    @JavascriptInterface
    public String takePickedMime() { synchronized (lock) { String s = pickedMime; pickedMime = null; return s == null ? "" : s; } }

    @JavascriptInterface
    public String takePickedFile() { synchronized (lock) { String s = pickedB64; pickedB64 = null; return s == null ? "" : s; } }

    @JavascriptInterface
    public void saveFile(final String name, final String text) {
        synchronized (lock) { pendingSave = text; }
        activity.runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, name);
            try {
                activity.startActivityForResult(i, REQ_SAVE);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(activity, "Kein Speichern-Dialog verfuegbar", Toast.LENGTH_SHORT).show();
                js("window.lbFileSaved && window.lbFileSaved(false)");
            }
        });
    }

    @JavascriptInterface
    public void copyText(final String text) {
        activity.runOnUiThread(() -> {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                Toast.makeText(activity, "Kopieren fehlgeschlagen", Toast.LENGTH_SHORT).show();
                return;
            }
            cm.setPrimaryClip(ClipData.newPlainText("Lichtblick", text));
        });
    }

    // ---- Erinnerungen ---------------------------------------------------

    @JavascriptInterface
    public void setReminders(final boolean mOn, final int mH, final int mM, final boolean eOn, final int eH, final int eM) {
        activity.runOnUiThread(() -> {
            if ((mOn || eOn) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
            }
            ReminderScheduler.save(activity, mOn, mH, mM, eOn, eH, eM);
            ReminderScheduler.scheduleAll(activity);
        });
    }

    @JavascriptInterface
    public boolean notificationsAllowed() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    @JavascriptInterface
    public String takeLaunchRound() { synchronized (lock) { String s = launchRound; launchRound = null; return s == null ? "" : s; } }

    /** Aus MainActivity.onCreate und onNewIntent. */
    void takeIntent(Intent intent, boolean running) {
        if (intent == null) return;
        String r = intent.getStringExtra(EXTRA_ROUND);
        if (r == null) return;
        // Extra entfernen, damit ein Neuaufbau der Activity die Runde nicht erneut oeffnet.
        intent.removeExtra(EXTRA_ROUND);
        synchronized (lock) { launchRound = r; }
        if (running) js("window.lbLaunch && window.lbLaunch()");
    }

    // ---- Ergebnisse ------------------------------------------------------

    /** Aus MainActivity.onActivityResult. */
    void onResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_SPEECH) {
            String text = "";
            if (resultCode == Activity.RESULT_OK && data != null) {
                ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (r != null && !r.isEmpty() && r.get(0) != null) text = r.get(0);
            }
            js("window.lbVoice && window.lbVoice(" + listenId + ",'" + (text.length() > 0 ? "heard" : "none") + "'," + JSONObject.quote(text) + ")");
        } else if (requestCode == REQ_OPEN) {
            Uri uri = (resultCode == Activity.RESULT_OK && data != null) ? data.getData() : null;
            if (uri != null) readPicked(uri);
        } else if (requestCode == REQ_SAVE) {
            String text;
            synchronized (lock) { text = pendingSave; pendingSave = null; }
            Uri target = (resultCode == Activity.RESULT_OK && data != null) ? data.getData() : null;
            boolean ok = false;
            if (target != null && text != null) {
                try (OutputStream os = activity.getContentResolver().openOutputStream(target, "wt")) {
                    if (os == null) throw new java.io.IOException("kein Stream");
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                    ok = true;
                } catch (Exception e) {
                    Toast.makeText(activity, "Speichern fehlgeschlagen", Toast.LENGTH_LONG).show();
                }
            }
            js("window.lbFileSaved && window.lbFileSaved(" + ok + ")");
        }
    }

    private void readPicked(Uri uri) {
        String name = "";
        try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception e) {
            // Name ist nur Zierde.
        }
        String mime = activity.getContentResolver().getType(uri);
        try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("kein Stream");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new java.io.IOException("Datei zu gross");
            }
            synchronized (lock) {
                pickedName = name == null ? "" : name;
                pickedMime = mime == null ? "" : mime;
                pickedB64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
            }
            js("window.lbFileReady && window.lbFileReady()");
        } catch (Exception e) {
            Toast.makeText(activity, "Datei konnte nicht gelesen werden (max. 30 MB)", Toast.LENGTH_LONG).show();
        }
    }
}
