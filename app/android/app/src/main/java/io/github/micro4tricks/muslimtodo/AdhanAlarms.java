package io.github.micro4tricks.muslimtodo;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The prayer alerts booked with the phone's alarm clock. The list (from js/native.js, or worked out
 * here by AdhanPlan.java) is kept in preferences so it can be booked again after a restart.
 * Each item: { at, kind, title, body, ... }: kind "adhan" (or none) plays the adhan { sound, stop,
 * silentOk }; kind "note" shows a notice { id }: the minutes before, the iqamah, or the chime.
 */
final class AdhanAlarms {

    static final String PREFS = "noon_adhan";
    private static final String KEY = "items";
    private static final String COUNT = "count";
    private static final int BASE = 5000; // request codes 5000.. (PrayerWidget uses 7)
    // Every request code ever used is below BASE + MAX (7 days of 5 prayers, each with up to three
    // alerts), so a cancel never trusts a stored count that a crash may have left too low.
    private static final int MAX = 120;
    private static final String LAST = "lastAt";

    private AdhanAlarms() {}

    static synchronized void save(Context ctx, String json) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply();
    }

    /** Cancels what was booked before and books every item still ahead. */
    static synchronized void bookAll(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        int old = Math.max(MAX, p.getInt(COUNT, 0));
        // Both kinds: an alarm is found again only by its action, and a notice's is not the adhan's.
        for (int i = 0; i < old; i++) {
            for (String action : new String[] { AdhanReceiver.ACTION_PLAY, AdhanReceiver.ACTION_NOTE }) {
                PendingIntent pi = PendingIntent.getBroadcast(ctx, BASE + i, new Intent(ctx, AdhanReceiver.class).setAction(action),
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
                if (pi != null) { am.cancel(pi); pi.cancel(); }
            }
        }
        int n = 0;
        JSONArray items;
        try {
            items = new JSONArray(p.getString(KEY, "[]"));
        } catch (Exception e) {
            // A broken list books nothing; the app sends a new one the next time it opens.
            items = new JSONArray();
        }
        long now = System.currentTimeMillis(), last = 0;
        for (int i = 0; i < items.length() && n < MAX; i++) {
            // One bad item is skipped; the others are still booked.
            try {
                JSONObject it = items.getJSONObject(i);
                long at = it.getLong("at");
                if (at <= now) continue;
                PendingIntent pi = intent(ctx, n, it, PendingIntent.FLAG_UPDATE_CURRENT);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    // Exact, even in doze; an exact alarm may start the player from the background.
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                }
                n++;
                last = Math.max(last, at);
            } catch (Exception e) {
                // Skip this one.
            }
        }
        p.edit().putInt(COUNT, n).putLong(LAST, last).apply();
    }

    /** The last instant on the list booked (0 when none). */
    static long lastAt(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST, 0);
    }

    private static PendingIntent intent(Context ctx, int k, JSONObject it, int flags) {
        Intent i = new Intent(ctx, AdhanReceiver.class).setAction(AdhanReceiver.ACTION_PLAY);
        if (it != null && "note".equals(it.optString("kind"))) {
            i.setAction(AdhanReceiver.ACTION_NOTE);
            i.putExtra("id", it.optInt("id", 1000));
            i.putExtra("title", it.optString("title", ""));
            i.putExtra("body", it.optString("body", ""));
        } else if (it != null) {
            i.putExtra("sound", it.optString("sound", "adhan_madinah"));
            i.putExtra("title", it.optString("title", ""));
            i.putExtra("body", it.optString("body", ""));
            i.putExtra("stop", it.optString("stop", "Stop"));
            i.putExtra("silentOk", it.optBoolean("silentOk", false));
        }
        return PendingIntent.getBroadcast(ctx, BASE + k, i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent openApp(Context ctx) {
        Intent open = new Intent(ctx, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, 4999, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
