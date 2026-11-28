package __PACKAGE__;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Calendar;

/**
 * Zwei taegliche Erinnerungen (Morgen "m", Abend "e"). Nach breathe-well,
 * erweitert auf zwei Zeiten. Die Einstellung liegt in eigenen
 * SharedPreferences, weil Receiver ausserhalb der WebView laufen und
 * localStorage nicht lesen koennen. Bewusst ein Einmal-Alarm je Erinnerung
 * (setAndAllowWhileIdle), der sich nach dem Ausloesen neu plant: braucht keine
 * SCHEDULE_EXACT_ALARM-Berechtigung, ein paar Minuten Drift sind egal.
 */
class ReminderScheduler {
    static final String PREFS = "lb_reminders";
    static final String CHANNEL_ID = "lb_daily";
    static final String EXTRA_SLOT = "slot";

    static void save(Context c, boolean mOn, int mH, int mM, boolean eOn, int eH, int eM) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("m_on", mOn).putInt("m_h", mH).putInt("m_m", mM)
                .putBoolean("e_on", eOn).putInt("e_h", eH).putInt("e_m", eM)
                .apply();
    }

    static void scheduleAll(Context c) {
        schedule(c, "m");
        schedule(c, "e");
    }

    /** Plant die naechste Erinnerung des Slots oder verwirft sie, wenn aus. */
    static void schedule(Context c, String slot) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = pendingIntent(c, slot);
        if (!p.getBoolean(slot + "_on", false)) {
            am.cancel(pi);
            return;
        }
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, p.getInt(slot + "_h", "m".equals(slot) ? 7 : 21));
        cal.set(Calendar.MINUTE, p.getInt(slot + "_m", "m".equals(slot) ? 0 : 30));
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis() + 30000) cal.add(Calendar.DAY_OF_YEAR, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
    }

    static boolean isOn(Context c, String slot) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(slot + "_on", false);
    }

    private static PendingIntent pendingIntent(Context c, String slot) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.putExtra(EXTRA_SLOT, slot);
        return PendingIntent.getBroadcast(c, "m".equals(slot) ? 1 : 2, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
