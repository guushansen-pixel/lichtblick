package __PACKAGE__;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
 * Seit 1.7:
 * saveFileAs(name, text, mime): wie saveFile, mit MIME-Typ (Markdown-Export).
 * lockAvailable() / unlock(title): Sperre ueber die Displaysperre des Handys
 *   (BiometricPrompt mit Fingerabdruck/Gesicht oder PIN, unter Android 9 der
 *   PIN-Dialog). Ergebnis ueber window.lbUnlocked(ok). Ohne Displaysperre gilt
 *   jedes unlock als erfolgreich, damit sich niemand aussperrt.
 * onAppState(resumed): aus MainActivity.onPause/onResume -> window.lbAppState.
 * pickBackupFolder() / backupFolder() / writeBackup(name, text, keep):
 *   automatische Sicherung in einen einmal gewaehlten Ordner (Storage Access
 *   Framework, dauerhafte Freigabe). Ergebnisse ueber window.lbFolderPicked(ok,
 *   name) und window.lbAutoBackupDone(ok, info). Behaelt die neuesten keep
 *   Dateien "lichtblick-auto-JJJJ-MM-TT.json", aeltere werden geloescht.
 * printHtml(title, html): Android-Druckdialog (auch "Als PDF speichern").
 *
 * Unbedenklich, weil der WebView nur das eigene gebuendelte Asset laedt.
 * Gelesen und geschrieben wird nativ ueber den ContentResolver, damit
 * setAllowContentAccess(false) im WebView unangetastet bleibt.
 */
public class LichtBridge {
    static final int REQ_SPEECH = 4861;
    static final int REQ_OPEN = 4862;
    static final int REQ_SAVE = 4863;
    static final int REQ_TREE = 4864;
    static final int REQ_UNLOCK = 4865;
    private static final String PREFS = "lichtblick";
    private static final String PREF_TREE = "backupTree";
    private static final String AUTO_PREFIX = "lichtblick-auto-";
    static final String EXTRA_ROUND = "lb_round";
    private static final int MAX_BYTES = 30 * 1024 * 1024;

    private final Activity activity;
    private final WebView webView;
    private final Object lock = new Object();
    private int listenId = 0;
    private String pickedName = null, pickedMime = null, pickedB64 = null;
    private String pendingSave = null;
    private WebView printView = null;   // haelt den Druck-WebView, bis gedruckt ist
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
        saveFileAs(name, text, "application/json");
    }

    @JavascriptInterface
    public void saveFileAs(final String name, final String text, final String mime) {
        final String type = mime == null || mime.isEmpty() ? "application/octet-stream" : mime;
        synchronized (lock) { pendingSave = text; }
        activity.runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(type);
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

    // ---- Sperre (seit 1.7) ----------------------------------------------

    @JavascriptInterface
    public boolean lockAvailable() {
        KeyguardManager km = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    @SuppressWarnings("deprecation")   // createConfirmDeviceCredentialIntent: nur noch unter Android 9
    @JavascriptInterface
    public void unlock(final String title) {
        activity.runOnUiThread(() -> {
            final String t = title == null || title.isEmpty() ? "Lichtblick entsperren" : title;
            if (!lockAvailable()) { unlocked(true); return; }   // keine Displaysperre: nicht aussperren
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.hardware.biometrics.BiometricPrompt.Builder b = new android.hardware.biometrics.BiometricPrompt.Builder(activity).setTitle(t);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                            | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL);
                } else {
                    setCredentialAllowed(b);
                }
                try {
                    b.build().authenticate(new CancellationSignal(), activity.getMainExecutor(),
                            new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) { unlocked(true); }

                                @Override
                                public void onAuthenticationError(int code, CharSequence msg) { unlocked(false); }
                                // onAuthenticationFailed: ein Fehlversuch, der Dialog bleibt offen
                            });
                } catch (Exception e) {
                    unlocked(false);
                }
            } else {
                KeyguardManager km = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
                Intent i = km == null ? null : km.createConfirmDeviceCredentialIntent(t, null);
                if (i == null) { unlocked(true); return; }
                try {
                    activity.startActivityForResult(i, REQ_UNLOCK);
                } catch (ActivityNotFoundException e) {
                    unlocked(false);
                }
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static void setCredentialAllowed(android.hardware.biometrics.BiometricPrompt.Builder b) {
        b.setDeviceCredentialAllowed(true);   // Android 9/10: Fingerabdruck oder PIN
    }

    private void unlocked(boolean ok) {
        js("window.lbUnlocked && window.lbUnlocked(" + ok + ")");
    }

    /** Aus MainActivity.onPause (false) und onResume (true). */
    void onAppState(boolean resumed) {
        js("window.lbAppState && window.lbAppState(" + resumed + ")");
    }

    // ---- Automatische Sicherung (seit 1.7) -------------------------------

    @JavascriptInterface
    public void pickBackupFolder() {
        activity.runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try {
                activity.startActivityForResult(i, REQ_TREE);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(activity, "Keine Ordnerauswahl verfuegbar", Toast.LENGTH_SHORT).show();
                js("window.lbFolderPicked && window.lbFolderPicked(false,'')");
            }
        });
    }

    private SharedPreferences prefs() { return activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** Gewaehlter Ordner, nur wenn die dauerhafte Schreibfreigabe noch besteht. */
    private Uri backupTree() {
        String s = prefs().getString(PREF_TREE, "");
        if (s == null || s.isEmpty()) return null;
        Uri tree = Uri.parse(s);
        for (UriPermission p : activity.getContentResolver().getPersistedUriPermissions()) {
            if (p.getUri().equals(tree) && p.isWritePermission()) return tree;
        }
        return null;
    }

    private String folderName(Uri tree) {
        Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        try (Cursor c = activity.getContentResolver().query(dir, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception e) {
            // nur Anzeige
        }
        return "Ordner";
    }

    @JavascriptInterface
    public String backupFolder() {
        try {
            Uri tree = backupTree();
            return tree == null ? "" : folderName(tree);
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface
    public void writeBackup(final String name, final String text, final int keep) {
        new Thread(() -> {
            boolean ok = false;
            String info;
            try {
                Uri tree = backupTree();
                if (tree == null) throw new java.io.IOException("Ordner nicht mehr erreichbar, bitte neu waehlen");
                if (name == null || !name.startsWith(AUTO_PREFIX)) throw new java.io.IOException("ungueltiger Dateiname");
                android.content.ContentResolver cr = activity.getContentResolver();
                String treeId = DocumentsContract.getTreeDocumentId(tree);
                Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, treeId);
                Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId);
                // Vorhandene Dateien: gleiche Datei von heute ueberschreiben, alte eigene loeschen
                List<String[]> own = new ArrayList<>();
                Uri target = null;
                try (Cursor c = cr.query(children, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
                    while (c != null && c.moveToNext()) {
                        String id = c.getString(0), n = c.getString(1);
                        if (n == null) continue;
                        if (n.equals(name)) target = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                        else if (n.matches("lichtblick-auto-\\d{4}-\\d\\d-\\d\\d\\.json")) own.add(new String[]{n, id});
                    }
                }
                if (target == null) target = DocumentsContract.createDocument(cr, dir, "application/json", name);
                if (target == null) throw new java.io.IOException("Datei liess sich nicht anlegen");
                try (OutputStream os = cr.openOutputStream(target, "wt")) {
                    if (os == null) throw new java.io.IOException("kein Stream");
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                }
                ok = true;
                // Neueste zuerst (Name enthaelt das Datum); die heutige zaehlt mit
                Collections.sort(own, (a, b) -> b[0].compareTo(a[0]));
                int deleted = 0;
                for (int i = Math.max(0, keep - 1); i < own.size(); i++) {
                    try {
                        if (DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, own.get(i)[1]))) deleted++;
                    } catch (Exception e) {
                        // nicht schlimm, beim naechsten Mal wieder
                    }
                }
                info = name + (deleted > 0 ? ", " + deleted + " alte entfernt" : "");
            } catch (Exception e) {
                info = e.getMessage() == null ? "Schreiben fehlgeschlagen" : e.getMessage();
            }
            js("window.lbAutoBackupDone && window.lbAutoBackupDone(" + ok + "," + JSONObject.quote(info) + ")");
        }, "Lichtblick-Sicherung").start();
    }

    // ---- Drucken (seit 1.7) ----------------------------------------------

    @JavascriptInterface
    public void printHtml(final String title, final String html) {
        activity.runOnUiThread(() -> {
            final String t = title == null || title.isEmpty() ? "Lichtblick" : title;
            final WebView pv = new WebView(activity);
            pv.getSettings().setJavaScriptEnabled(false);
            pv.getSettings().setAllowFileAccess(false);
            pv.getSettings().setAllowContentAccess(false);
            pv.setWebViewClient(new WebViewClient() {
                private boolean done = false;

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }

                @Override
                public void onPageFinished(WebView view, String url) {
                    if (done) return;
                    done = true;
                    PrintManager pm = (PrintManager) activity.getSystemService(Context.PRINT_SERVICE);
                    if (pm == null) {
                        Toast.makeText(activity, "Drucken ist auf diesem Geraet nicht verfuegbar", Toast.LENGTH_LONG).show();
                        return;
                    }
                    pm.print(t, view.createPrintDocumentAdapter(t), new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
                }
            });
            printView = pv;
            pv.loadDataWithBaseURL(null, html == null ? "" : html, "text/html", "utf-8", null);
        });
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
        } else if (requestCode == REQ_UNLOCK) {
            unlocked(resultCode == Activity.RESULT_OK);
        } else if (requestCode == REQ_TREE) {
            Uri tree = (resultCode == Activity.RESULT_OK && data != null) ? data.getData() : null;
            boolean ok = false;
            String name = "";
            if (tree != null) {
                try {
                    activity.getContentResolver().takePersistableUriPermission(tree,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    // alte Freigabe zurueckgeben, damit sich keine ansammeln
                    String old = prefs().getString(PREF_TREE, "");
                    if (old != null && !old.isEmpty() && !old.equals(tree.toString())) {
                        try {
                            activity.getContentResolver().releasePersistableUriPermission(Uri.parse(old),
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        } catch (Exception e) {
                            // war schon weg
                        }
                    }
                    prefs().edit().putString(PREF_TREE, tree.toString()).apply();
                    name = folderName(tree);
                    ok = true;
                } catch (Exception e) {
                    Toast.makeText(activity, "Ordner konnte nicht freigegeben werden", Toast.LENGTH_LONG).show();
                }
            }
            js("window.lbFolderPicked && window.lbFolderPicked(" + ok + "," + JSONObject.quote(name) + ")");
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
