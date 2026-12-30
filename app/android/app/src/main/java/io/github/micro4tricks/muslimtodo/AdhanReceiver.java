package io.github.micro4tricks.muslimtodo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import androidx.core.content.ContextCompat;

/**
 * Starts the adhan at prayer time, shows the other prayer notices, stops the adhan from its
 * notification, and books again after a restart, a change of clock or zone, and on the half-hourly check.
 */
public class AdhanReceiver extends BroadcastReceiver {

    static final String ACTION_PLAY = "io.github.micro4tricks.muslimtodo.ADHAN_PLAY";
    static final String ACTION_STOP = "io.github.micro4tricks.muslimtodo.ADHAN_STOP";
    static final String ACTION_NOTE = "io.github.micro4tricks.muslimtodo.ADHAN_NOTE";
    /** The channel js/native.js makes for the prayer notices, with its chime. */
    private static final String NOTE_CHANNEL = "alerts-v2";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String action = intent.getAction();
        if (ACTION_PLAY.equals(action)) {
            Intent s = new Intent(ctx, AdhanService.class).putExtras(intent);
            try {
                ContextCompat.startForegroundService(ctx, s);
            } catch (Exception e) {
                // Android 12+ may refuse a background start (ForegroundServiceStartNotAllowedException):
                // the adhan's notice still comes, without its sound.
                Log.w("NoonAdhan", "player not started, notice only", e);
                try {
                    NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) nm.notify(AdhanService.NOTE_ID, AdhanService.notification(ctx,
                        intent.getStringExtra("title"), intent.getStringExtra("body"), intent.getStringExtra("stop")));
                } catch (Exception ignored) { }
            }
        } else if (ACTION_NOTE.equals(action)) {
            note(ctx, intent.getIntExtra("id", 1000), intent.getStringExtra("title"), intent.getStringExtra("body"));
        } else if (ACTION_STOP.equals(action)) {
            ctx.stopService(new Intent(ctx, AdhanService.class));
        } else if (AdhanPlan.ACTION_CHECK.equals(action)) {
            AdhanPlan.check(ctx, false, goAsync());
        } else {
            // Boot or an update: put back an alarm volume a killed player left changed.
            if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
                AdhanService.restoreAlarm(ctx);
            }
            // Boot, an update, exact alarms just allowed, or the clock or time zone changed: book them
            // all again, then see whether the phone is somewhere else now (AdhanPlan.java): a new zone
            // means a journey, and the times are worked out again for where the phone is.
            AdhanAlarms.bookAll(ctx);
            boolean zone = Intent.ACTION_TIMEZONE_CHANGED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action);
            AdhanPlan.watch(ctx);
            AdhanPlan.check(ctx, zone, goAsync());
        }
    }

    /** A prayer notice (the minutes before, the iqamah, or the chime instead of the adhan). */
    private static void note(Context ctx, int id, String title, String body) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(NOTE_CHANNEL) == null) {
            // Made by the page on the first start; made here alike if it is missing.
            NotificationChannel ch = new NotificationChannel(NOTE_CHANNEL, "Prayer alerts", NotificationManager.IMPORTANCE_HIGH);
            int chime = ctx.getResources().getIdentifier("noon_chime", "raw", ctx.getPackageName());
            if (chime != 0) ch.setSound(Uri.parse("android.resource://" + ctx.getPackageName() + "/" + chime),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            ch.enableVibration(true);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        try {
            nm.notify(id, new NotificationCompat.Builder(ctx, NOTE_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_notify)
                .setContentTitle(title == null ? "" : title)
                .setContentText(body == null ? "" : body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body == null ? "" : body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(AdhanAlarms.openApp(ctx))
                .setAutoCancel(true)
                .build());
        } catch (SecurityException e) {
            Log.w("NoonAdhan", "notices not allowed", e);
        }
    }
}
