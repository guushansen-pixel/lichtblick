package __PACKAGE__;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.webkit.JavascriptInterface;

/**
 * Health-OS-Tagesbericht, Senderseite. Aus der Web-App erreichbar als
 * window.HealthOS: send(datum, text) legt den heutigen Exporttext still in
 * den Briefkasten von HealthLog (HealthOsInbox, nur fuer Apps mit Daniels
 * Signatur). Ist HealthLog nicht installiert, passiert nichts.
 *
 * GEMEINSAME DATEI: Original in health-logger\android-src\HealthOsBridge.java,
 * Kopien in koerper-labor, gym-coach, reha-coach, breathe-well,
 * sehkraft-trainer, lichtblick, sorgen-kompass. Aenderungen ueberall
 * nachziehen. Der Wrapper braucht im Manifest
 * <queries><package android:name="com.daniel.healthlog" /></queries>.
 */
public class HealthOsBridge {
    static final Uri INBOX = Uri.parse("content://com.daniel.healthlog.inbox/day");
    private final Context context;

    HealthOsBridge(Context context) { this.context = context.getApplicationContext(); }

    @JavascriptInterface
    public void send(final String date, final String text) {
        if (date == null || text == null || text.trim().isEmpty()) return;
        new Thread(() -> {
            try {
                ContentValues v = new ContentValues();
                v.put("date", date);
                v.put("text", text);
                context.getContentResolver().insert(INBOX, v);
            } catch (Exception ignored) {
                // HealthLog fehlt oder ist zu alt: still nichts tun
            }
        }, "HealthOS-send").start();
    }

    /**
     * Verlauf aus HealthLog (ab 1.7) ab since als JSON {datum: {row, hl, oura, apps}};
     * "" ohne HealthLog 1.7. Genutzt von der Gym-Coach-Tagesform.
     */
    @JavascriptInterface
    public String history(String since) {
        try (android.database.Cursor c = context.getContentResolver().query(Uri.parse("content://com.daniel.healthlog.inbox/history"), null, null, new String[] { since == null ? "" : since }, null)) {
            if (c == null) return "";
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            while (c.moveToNext()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(org.json.JSONObject.quote(c.getString(0))).append(':').append(c.getString(1));
            }
            return sb.append('}').toString();
        } catch (Exception e) { return ""; }
    }

    /** Ist HealthLog (Sammelstelle) installiert? */
    @JavascriptInterface
    public boolean available() {
        try { context.getPackageManager().getPackageInfo("com.daniel.healthlog", 0); return true; } catch (Exception e) { return false; }
    }
}
