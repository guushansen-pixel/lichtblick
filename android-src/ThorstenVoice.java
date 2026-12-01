package __PACKAGE__;

import android.app.Activity;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Eingebaute Stimme "Thorsten" (Piper, CC0) ueber sherpa-onnx 1.13.8 – Kopie aus
 * sorgen-kompass/android-src/ThorstenVoice.java (dort am Pixel erprobt), wie in
 * Fundus (second-brain/android-src/FundusVoice.java), hier fuer einzelne
 * Aeusserungen: speak(id, text) spricht den Text Satz fuer Satz und meldet
 * erst "spoken", wenn der Ton wirklich zu Ende ist (danach oeffnet der
 * Fahrmodus das Mikrofon). Komplett offline.
 * sherpa-onnx NICHT auf 2.x heben: dort fehlt espeak-ng (deutsche Aussprache).
 */
class ThorstenVoice {
    interface Done { void done(int id, String kind); }

    private static final String DIR = "tts";
    private static final String MODEL = DIR + "/de_DE-thorsten-medium.onnx";
    private static final String TOKENS = DIR + "/tokens.txt";
    private static final String DATA_VERSION = "thorsten-1";

    private static OfflineTts engine;
    private static final Object lock = new Object();

    private final Activity activity;
    private final Done done;
    private volatile int session = 0;
    private volatile AudioTrack track;

    ThorstenVoice(Activity activity, Done done) {
        this.activity = activity;
        this.done = done;
    }

    static boolean installed(Activity a) {
        try (InputStream in = a.getAssets().open(TOKENS)) { return true; } catch (Exception e) { return false; }
    }

    /** Im Hintergrund vorladen, damit der erste Satz ohne Wartezeit kommt. */
    void warmUp() { new Thread(() -> { try { engine(); } catch (Throwable t) { Log.e("ThorstenVoice", "Vorladen", t); } }, "Thorsten-warm").start(); }

    private OfflineTts engine() throws Exception {
        synchronized (lock) {
            if (engine != null) return engine;
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(MODEL);
            vits.setTokens(TOKENS);
            vits.setDataDir(copyEspeakData());
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(2);
            model.setDebug(false);
            model.setProvider("cpu");
            OfflineTtsConfig cfg = new OfflineTtsConfig();
            cfg.setModel(model);
            cfg.setMaxNumSentences(1);
            engine = new OfflineTts(activity.getAssets(), cfg);
            return engine;
        }
    }

    private String copyEspeakData() throws Exception {
        File root = new File(activity.getFilesDir(), "espeak-ng-data");
        File marker = new File(root, ".version");
        if (marker.exists()) {
            try (InputStream in = new FileInputStream(marker)) {
                byte[] b = new byte[64]; int n = in.read(b);
                if (n > 0 && new String(b, 0, n, "UTF-8").trim().equals(DATA_VERSION)) return root.getAbsolutePath();
            }
        }
        copyAssetDir(activity.getAssets(), DIR + "/espeak-ng-data", root);
        try (OutputStream out = new FileOutputStream(marker)) { out.write(DATA_VERSION.getBytes("UTF-8")); }
        return root.getAbsolutePath();
    }

    private static void copyAssetDir(AssetManager am, String from, File to) throws Exception {
        String[] list = am.list(from);
        if (list == null || list.length == 0) {
            to.getParentFile().mkdirs();
            try (InputStream in = am.open(from); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return;
        }
        to.mkdirs();
        for (String n : list) copyAssetDir(am, from + "/" + n, new File(to, n));
    }

    /** Text an Satzenden aufteilen (lange Texte erzeugen schneller den ersten Ton). */
    static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        for (String s : text.split("(?<=[.!?…])\\s+")) { s = s.trim(); if (!s.isEmpty()) out.add(s); }
        return out;
    }

    void speak(final int id, final String text, final float rate) {
        stop();
        session = id;
        final List<String> parts = sentences(text == null ? "" : text);
        final float speed = Math.max(0.5f, Math.min(2.5f, rate));
        final BlockingQueue<float[]> q = new ArrayBlockingQueue<>(3);
        final float[] END = new float[0];

        new Thread(() -> {
            try {
                OfflineTts tts = engine();
                for (String s : parts) {
                    if (session != id) return;
                    float[] pcm = tts.generate(s, 0, speed).getSamples();
                    while (session == id && !q.offer(pcm, 200, TimeUnit.MILLISECONDS)) { /* warten */ }
                }
                while (session == id && !q.offer(END, 200, TimeUnit.MILLISECONDS)) { /* warten */ }
            } catch (Throwable t) {
                Log.e("ThorstenVoice", "Erzeugen", t);
                if (session == id) { session = 0; done.done(id, "error"); }
            }
        }, "Thorsten-gen").start();

        new Thread(() -> {
            AudioTrack t = null;
            long written = 0;
            int sr = 22050;
            try {
                while (session == id) {
                    float[] pcm = q.poll(200, TimeUnit.MILLISECONDS);
                    if (pcm == null) continue;
                    if (pcm == END) break;
                    if (t == null) {
                        synchronized (lock) { if (engine != null) sr = engine.sampleRate(); }
                        int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
                        t = new AudioTrack.Builder()
                                .setAudioAttributes(new AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                                .setAudioFormat(new AudioFormat.Builder()
                                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                        .setSampleRate(sr)
                                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                                .setTransferMode(AudioTrack.MODE_STREAM)
                                // Vielfaches von 4 Byte (float mono), sonst lehnt Android ab
                                .setBufferSizeInBytes(Math.max(min, sr * 4 / 2))
                                .build();
                        track = t;
                        t.play();
                    }
                    written += write(t, pcm, id);
                    written += write(t, new float[sr / 5], id);   // 200 ms Atempause
                }
                // Erst melden, wenn alles abgespielt ist (sonst hoert das Mikrofon die Stimme)
                if (t != null) {
                    while (session == id && t.getPlaybackHeadPosition() < written - sr / 10) Thread.sleep(20);
                }
                if (session == id) { session = 0; done.done(id, "spoken"); }
            } catch (Throwable e) {
                Log.e("ThorstenVoice", "Abspielen", e);
                if (session == id) { session = 0; done.done(id, "error"); }
            } finally {
                if (t != null) { try { t.stop(); } catch (Exception ignored) { } t.release(); }
                if (track == t) track = null;
            }
        }, "Thorsten-play").start();
    }

    private int write(AudioTrack t, float[] pcm, int id) {
        int off = 0;
        while (off < pcm.length && session == id) {
            int n = t.write(pcm, off, Math.min(4096, pcm.length - off), AudioTrack.WRITE_BLOCKING);
            if (n <= 0) break;
            off += n;
        }
        return off;
    }

    void stop() {
        session = 0;
        AudioTrack t = track;
        if (t != null) { try { t.pause(); t.flush(); } catch (Exception ignored) { } }
    }
}
