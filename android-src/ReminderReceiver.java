package __PACKAGE__;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.Calendar;

/** Zeigt die Morgen- oder Abend-Erinnerung und plant den naechsten Tag.
 *  Ein Tipp oeffnet die App direkt in der passenden Runde (Extra lb_round). */
public class ReminderReceiver extends BroadcastReceiver {
    private static final String[] MORNING = {
            "Guten Morgen. Wofür bist du heute dankbar?",
            "Drei Dinge, die gut sind, und eine Absicht für den Tag.",
            "Was würde heute großartig machen?"
    };
    private static final String[] EVENING = {
            "Welche drei Lichtblicke hatte dein Tag?",
            "Bevor der Tag endet: Was war gut, und wie kam es dazu?",
            "Kurz zurückschauen, dann ruhig einschlafen."
    };

    @SuppressWarnings("deprecation") // Notification.Builder(context) ohne Channel fuer API < 26
    @Override
    public void onReceive(Context context, Intent intent) {
        String slot = intent.getStringExtra(ReminderScheduler.EXTRA_SLOT);
        if (!"m".equals(slot) && !"e".equals(slot)) return;
        if (!ReminderScheduler.isOn(context, slot)) return;
        boolean morning = "m".equals(slot);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(new NotificationChannel(
                    ReminderScheduler.CHANNEL_ID, "Tägliche Erinnerung", NotificationManager.IMPORTANCE_DEFAULT));
        }

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra(LichtBridge.EXTRA_ROUND, slot);
        PendingIntent content = PendingIntent.getActivity(context, morning ? 11 : 12, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String[] texts = morning ? MORNING : EVENING;
        String text = texts[Calendar.getInstance().get(Calendar.DAY_OF_YEAR) % texts.length];
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, ReminderScheduler.CHANNEL_ID)
                : new Notification.Builder(context);
        Notification n = b.setContentTitle(morning ? "☀ Lichtblick am Morgen" : "☾ Lichtblick am Abend")
                .setContentText(text)
                .setSmallIcon(context.getApplicationInfo().icon)
                .setContentIntent(content)
                .setAutoCancel(true)
                .build();

        boolean canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        if (canNotify) nm.notify(morning ? 1 : 2, n);

        ReminderScheduler.schedule(context, slot);
    }
}
