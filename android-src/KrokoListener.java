package __PACKAGE__;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import com.k2fsa.sherpa.onnx.EndpointConfig;
import com.k2fsa.sherpa.onnx.EndpointRule;
import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.io.InputStream;

/**
 * Kopie aus sorgen-kompass/android-src/KrokoListener.java (dort am Pixel erprobt).
 * Eingebaute Spracherkennung, komplett offline: Kroko-Zipformer Deutsch
 * (Banafo, CC BY-SA 4.0) ueber sherpa-onnx 1.13.8, fortlaufend (Streaming).
 * Liefert dieselben Ereignisse wie der Google-Weg in VoiceBridge:
 * "ready" (Mikrofon offen), "partial" (Zwischenstand), dann "heard" | "none".
 * Ein listen = ein Stueck bis zur Pause (Endpunkt-Regeln unten); lange
 * Antworten setzt die Web-App wie bisher zusammen, nur ohne die Anlaufzeit
 * des Google-Dienstes zwischen den Stuecken.
 */
class KrokoListener {
    interface Out { void emit(int id, String kind, String text); }

    private static final String DIR = "asr";
    private static final int RATE = 16000;
    private static OnlineRecognizer engine;
    private static final Object lock = new Object();

    private final Activity activity;
    private final Out out;
    private volatile int session = 0;

    KrokoListener(Activity activity, Out out) {
        this.activity = activity;
        this.out = out;
    }

    static boolean installed(Activity a) {
        try (InputStream in = a.getAssets().open(DIR + "/tokens.txt")) { return true; } catch (Exception e) { return false; }
    }

    private OnlineRecognizer engine() {
        synchronized (lock) {
            if (engine != null) return engine;
            OnlineTransducerModelConfig t = new OnlineTransducerModelConfig();
            t.setEncoder(DIR + "/encoder.onnx");
            t.setDecoder(DIR + "/decoder.onnx");
            t.setJoiner(DIR + "/joiner.onnx");
            OnlineModelConfig m = new OnlineModelConfig();
            m.setTransducer(t);
            m.setTokens(DIR + "/tokens.txt");
            m.setNumThreads(2);
            m.setDebug(false);
            m.setProvider("cpu");
            FeatureConfig f = new FeatureConfig();
            f.setSampleRate(RATE);
            f.setFeatureDim(80);
            EndpointConfig ep = new EndpointConfig(
                    new EndpointRule(false, 6.0f, 0.0f),    // gar nichts gesagt: nach 6 s aufhoeren
                    new EndpointRule(true, 1.6f, 0.0f),     // nach dem Sprechen: 1,6 s Pause = Ende des Stuecks
                    new EndpointRule(false, 0.0f, 40.0f));  // spaetestens nach 40 s
            OnlineRecognizerConfig c = new OnlineRecognizerConfig();
            c.setFeatConfig(f);
            c.setModelConfig(m);
            c.setEndpointConfig(ep);
            c.setEnableEndpoint(true);
            c.setDecodingMethod("greedy_search");
            engine = new OnlineRecognizer(activity.getAssets(), c);
            return engine;
        }
    }

    /** Im Hintergrund vorladen (Modell ~70 MB), damit das erste Zuhoeren sofort beginnt. */
    void warmUp() { new Thread(() -> { try { engine(); } catch (Throwable e) { Log.e("KrokoListener", "Vorladen", e); } }, "Kroko-warm").start(); }

    /** Satzanfang gross, sonst wie erkannt (das Modell liefert Kleinbuchstaben ohne Satzzeichen). */
    static String tidy(String s) {
        s = s == null ? "" : s.trim().replaceAll("\\s+", " ");
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    @SuppressLint("MissingPermission")   // VoiceBridge prueft RECORD_AUDIO vorher
    void listen(final int id, final Runnable onReady) {
        stop();
        session = id;
        new Thread(() -> {
            AudioRecord rec = null;
            OnlineStream stream = null;
            String last = "";
            try {
                OnlineRecognizer r = engine();
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE * 2));
                rec.startRecording();
                stream = r.createStream("");
                if (session != id) return;
                if (onReady != null) onReady.run();
                out.emit(id, "ready", "");
                short[] buf = new short[RATE / 10];          // 100 ms
                float[] f = new float[buf.length];
                while (session == id) {
                    int n = rec.read(buf, 0, buf.length);
                    if (n <= 0) continue;
                    float[] chunk = n == f.length ? f : new float[n];
                    for (int i = 0; i < n; i++) chunk[i] = buf[i] / 32768f;
                    stream.acceptWaveform(chunk, RATE);
                    while (r.isReady(stream)) r.decode(stream);
                    String text = tidy(r.getResult(stream).getText());
                    if (!text.equals(last) && !text.isEmpty()) { last = text; out.emit(id, "partial", text); }
                    if (r.isEndpoint(stream)) break;
                }
                if (session == id) {
                    session = 0;
                    out.emit(id, last.isEmpty() ? "none" : "heard", last);
                }
            } catch (Throwable e) {
                Log.e("KrokoListener", "Zuhoeren", e);
                if (session == id) { session = 0; out.emit(id, "unavailable", ""); }
            } finally {
                if (rec != null) { try { rec.stop(); } catch (Exception ignored) { } rec.release(); }
                if (stream != null) { try { stream.release(); } catch (Exception ignored) { } }
            }
        }, "Kroko-listen").start();
    }

    void stop() { session = 0; }
}
