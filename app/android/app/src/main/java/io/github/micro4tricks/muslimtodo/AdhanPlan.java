package io.github.micro4tricks.muslimtodo;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.core.content.ContextCompat;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The prayer alerts worked out on the phone itself, for when the app is closed and the phone has
 * moved: another time zone (a flight), or another town when location may be read in the background.
 * Also tops the list up when the app has not been opened for days, so the adhan never runs out.
 *
 * The page sends what it needs with each booking (js/native.js `planInput`): the place, the method,
 * the user's minutes, the alert settings and the words in the app's language. The booking made here
 * follows the same rules as js/native.js `plan()`, and its times are PrayerMath's, which match the
 * page's to the minute (tools/test_prayer_math.mjs). The next time the app opens it books again itself.
 */
final class AdhanPlan {

    private static final String TAG = "NoonAdhan";
    private static final String INPUT = "plan";
    static final String ACTION_CHECK = "io.github.micro4tricks.muslimtodo.ADHAN_CHECK";
    private static final int DAYS = 7;
    /** Fewer days than this left on the list and it is booked again. */
    private static final long TOP_UP = 4 * 86400000L;
    /** A move this far changes the times by about a minute (as js/astro.js MOVE_KM). */
    private static final double MOVE_KM = 5;
    /** A location older than this is asked for again. */
    private static final long STALE = 20 * 60000L;

    private AdhanPlan() {}

    static void save(Context ctx, String json) {
        if (json == null || json.isEmpty()) return;
        prefs(ctx).edit().putString(INPUT, json).apply();
        watch(ctx);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(AdhanAlarms.PREFS, Context.MODE_PRIVATE);
    }

    /** The check every half hour or so (inexact: the phone gathers it with other work). */
    static void watch(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(ctx, AdhanReceiver.class).setAction(ACTION_CHECK);
        // Set once: setting it again would push the next check back each time.
        if (PendingIntent.getBroadcast(ctx, 4997, i, PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE) != null) return;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 4997, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HALF_HOUR, AlarmManager.INTERVAL_HALF_HOUR, pi);
    }

    /** The place the phone last booked for (the page takes it when it is newer than its own), or null. */
    static JSONObject place(Context ctx) {
        JSONObject in = input(ctx);
        return in == null ? null : in.optJSONObject("place");
    }

    static boolean granted(Context ctx, String perm) {
        return ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED;
    }

    /** May the location be read while the app is closed? */
    static boolean backgroundLocation(Context ctx) {
        boolean fg = granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) || granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION);
        if (!fg) return false;
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION);
    }

    /**
     * Called by AdhanReceiver: on a change of time zone or clock, after a restart, and on the half-hourly
     * check. Finishes `done` (goAsync) when the work is over.
     */
    static void check(Context ctx, boolean zoneChanged, BroadcastReceiver.PendingResult done) {
        JSONObject in = input(ctx);
        if (in == null) { finish(done); return; }
        JSONObject place = in.optJSONObject("place");
        boolean auto = place != null && place.optBoolean("auto", false);
        if (auto && backgroundLocation(ctx)) {
            // A change of zone or clock comes as a broadcast that must end within about ten seconds;
            // the half-hourly check and a restart may take longer.
            locate(ctx, zoneChanged ? 7000 : 30000, (loc) -> {
                try {
                    if (loc == null) Log.i(TAG, "check: no location to be had");
                    if (loc != null) moveTo(ctx, in, loc.getLatitude(), loc.getLongitude(), loc.hasAccuracy() ? loc.getAccuracy() : 0, false);
                    else if (!byZone(ctx, in)) topUp(ctx, in, zoneChanged);
                } catch (Exception e) { Log.w(TAG, "check", e); }
                finish(done);
            });
            return;
        }
        try {
            if (!(auto && byZone(ctx, in))) topUp(ctx, in, zoneChanged);
        } catch (Exception e) { Log.w(TAG, "check", e); }
        finish(done);
    }

    private static void finish(BroadcastReceiver.PendingResult done) {
        if (done != null) try { done.finish(); } catch (Exception ignored) { }
    }

    private static JSONObject input(Context ctx) {
        try {
            String raw = prefs(ctx).getString(INPUT, "");
            return raw.isEmpty() ? null : new JSONObject(raw);
        } catch (Exception e) { return null; }
    }

    /** Books again for the same place when the list runs short (or the clock or zone changed). */
    private static void topUp(Context ctx, JSONObject in, boolean force) throws Exception {
        if (force || AdhanAlarms.lastAt(ctx) - System.currentTimeMillis() < TOP_UP) book(ctx, in);
    }

    /** A fix: kept when far enough from the place, or in another zone or country; then booked. */
    private static void moveTo(Context ctx, JSONObject in, double lat, double lon, double accuracy, boolean byZone) throws Exception {
        JSONObject place = in.getJSONObject("place");
        JSONArray cities = in.getJSONArray("cities");
        double[][] ll = new double[cities.length()][];
        for (int i = 0; i < cities.length(); i++) { JSONArray c = cities.getJSONArray(i); ll[i] = new double[] { c.getDouble(0), c.getDouble(1) }; }
        int near = PrayerMath.nearest(ll, lat, lon);
        JSONArray city = cities.getJSONArray(near);
        String zone = TimeZone.getDefault().getID();
        String tz = zone != null && !zone.isEmpty() ? zone : city.getString(3);
        String country = city.getString(2);
        double dist = PrayerMath.km(place.optDouble("lat"), place.optDouble("lon"), lat, lon);
        boolean moved = !(dist < Math.max(MOVE_KM, accuracy / 1000)) || !tz.equals(place.optString("tz")) || !country.equals(place.optString("country"));
        if (!moved) { Log.i(TAG, "check: same place"); topUp(ctx, in, false); return; }
        place.put("lat", lat).put("lon", lon).put("tz", tz).put("country", country).put("near", near).put("byZone", byZone).put("at", System.currentTimeMillis());
        prefs(ctx).edit().putString(INPUT, in.toString()).apply();
        Log.i(TAG, "the phone moved: alerts booked for the new place");
        book(ctx, in);
    }

    /** No fix, but the phone's zone is not the place's: the first listed city of that zone stands in. */
    private static boolean byZone(Context ctx, JSONObject in) throws Exception {
        String zone = TimeZone.getDefault().getID();
        JSONObject place = in.getJSONObject("place");
        if (zone == null || zone.equals(place.optString("tz"))) return false;
        JSONArray cities = in.getJSONArray("cities");
        for (int i = 0; i < cities.length(); i++) {
            JSONArray c = cities.getJSONArray(i);
            if (zone.equals(c.getString(3))) { moveTo(ctx, in, c.getDouble(0), c.getDouble(1), 0, true); return true; }
        }
        return false;
    }

    interface Fix { void got(Location loc); }

    /**
     * The phone's newest location, asked for afresh when the last one is old: by Wi-Fi and cell towers
     * first, then (a phone without them) by satellite, each for at most 15 seconds.
     */
    private static void locate(Context ctx, long budget, Fix cb) {
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) { cb.got(null); return; }
        Location best = null;
        try {
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (SecurityException e) { cb.got(null); return; }
        // An old position is not where the phone is now: none rather than the town it left.
        if (best != null && System.currentTimeMillis() - best.getTime() < STALE) { cb.got(best); return; }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) { cb.got(null); return; }
        java.util.ArrayList<String> ways = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) ways.add(LocationManager.FUSED_PROVIDER);
        else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) ways.add(LocationManager.NETWORK_PROVIDER);
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) ways.add(LocationManager.GPS_PROVIDER);
        ask(ctx, lm, ways, 0, System.currentTimeMillis() + budget, cb);
    }

    private static void ask(Context ctx, LocationManager lm, java.util.List<String> ways, int i, long deadline, Fix cb) {
        long left = deadline - System.currentTimeMillis();
        if (i >= ways.size() || left < 1000) { cb.got(null); return; }
        Handler h = new Handler(Looper.getMainLooper());
        CancellationSignal stop = new CancellationSignal();
        final boolean[] answered = { false };
        Runnable next = () -> { if (!answered[0]) { answered[0] = true; stop.cancel(); ask(ctx, lm, ways, i + 1, deadline, cb); } };
        h.postDelayed(next, Math.min(15000, left));
        try {
            lm.getCurrentLocation(ways.get(i), stop, ctx.getMainExecutor(), (loc) -> {
                if (answered[0]) return;
                answered[0] = true;
                h.removeCallbacks(next);
                if (loc != null) cb.got(loc); else ask(ctx, lm, ways, i + 1, deadline, cb);
            });
        } catch (Exception e) {
            if (!answered[0]) { answered[0] = true; h.removeCallbacks(next); ask(ctx, lm, ways, i + 1, deadline, cb); }
        }
    }

    // ---- the booking: the rules of js/native.js plan() ----

    private static final String[] NAMES = { "fajr", "dhuhr", "asr", "maghrib", "isha" };

    static void book(Context ctx, JSONObject in) throws Exception {
        JSONObject place = in.getJSONObject("place");
        JSONObject s = in.optJSONObject("settings");
        JSONObject text = in.optJSONObject("text");
        if (s == null || text == null) return;
        String country = place.optString("country");
        String key = in.optString("method", "");
        JSONObject methods = in.getJSONObject("methods");
        if (key.isEmpty() || !methods.has(key)) key = in.getJSONObject("countryMethod").optString(country, "mwl");
        JSONObject m = methods.getJSONObject(key);
        PrayerMath.Method method = new PrayerMath.Method(m.optDouble("fajr", 18), m.optDouble("isha", 0), m.optDouble("ishaMin", 0));
        JSONObject offs = in.optJSONObject("offsets");
        double[] off = new double[PrayerMath.KEYS.length];
        if (offs != null) for (int k = 0; k < off.length; k++) if (k != PrayerMath.SUNSET) off[k] = offs.optDouble(PrayerMath.KEYS[k], 0);
        long now = System.currentTimeMillis();
        PrayerMath.Day[] days = PrayerMath.days(place.getDouble("lat"), place.getDouble("lon"), place.getString("tz"), now, DAYS,
            method, in.optDouble("asr", 1), off);

        JSONArray items = new JSONArray();
        if (s.optBoolean("enabled", true) && s.optBoolean("notify", true)) {
            JSONObject iqBy = s.optJSONObject("iqamahBy");
            int iqAll = s.optInt("iqamah", 0);
            int[] iqamah = new int[NAMES.length];
            for (int i = 0; i < NAMES.length; i++) iqamah[i] = iqBy != null && iqBy.has(NAMES[i]) && !iqBy.isNull(NAMES[i]) ? iqBy.optInt(NAMES[i], iqAll) : iqAll;
            for (PrayerMath.Alert a : PrayerMath.alerts(days, now, s.optInt("before", 10), s.optString("sound", "madinah"), s.optString("fajrSound", ""), iqamah)) {
                String k = NAMES[a.prayer];
                if (a.adhan()) {
                    items.put(new JSONObject().put("at", a.at).put("kind", "adhan").put("sound", "adhan_" + a.sound).put("title", pick(text, "due", k))
                        .put("body", text.optString("dueBody", "")).put("stop", text.optString("stop", "Stop")).put("silentOk", s.optBoolean("silentOk", false)));
                } else if (a.what == PrayerMath.Alert.DUE) {
                    items.put(note(a.at, a.id, pick(text, "due", k), text.optString("dueBody", "")));
                } else if (a.what == PrayerMath.Alert.SOON) {
                    items.put(note(a.at, a.id, pick(text, "soon", k), pick(text, "soonBody", k)));
                } else {
                    items.put(note(a.at, a.id, pick(text, "iq", k), text.optString("iqBody", "")));
                }
            }
        }
        AdhanAlarms.save(ctx, items.toString());
        AdhanAlarms.bookAll(ctx);
        widget(ctx, in, days, text);
    }

    private static String pick(JSONObject text, String group, String k) {
        JSONObject g = text.optJSONObject(group);
        return g == null ? "" : g.optString(k, "");
    }

    private static JSONObject note(long at, int id, String title, String body) throws Exception {
        return new JSONObject().put("at", at).put("kind", "note").put("id", id).put("title", title).put("body", body);
    }

    /** The home-screen widget, in the format js/native.js updateWidget() writes. */
    private static void widget(Context ctx, JSONObject in, PrayerMath.Day[] days, JSONObject text) throws Exception {
        JSONObject place = in.getJSONObject("place");
        String name = text.optString("placeName", "");
        JSONArray names = text.optJSONArray("cityNames");
        if (place.has("near") && names != null && place.optInt("near", -1) >= 0 && place.optInt("near") < names.length()) {
            name = text.optString("mine", "") + " (" + text.optString("near", "") + " " + names.getString(place.getInt("near")) + ")";
        }
        JSONArray out = new JSONArray();
        for (PrayerMath.Day day : days) {
            JSONArray list = new JSONArray();
            for (int i = 0; i < PrayerMath.PRAYERS.length; i++) {
                double h = day.hours[PrayerMath.PRAYERS[i]];
                if (!PrayerMath.finite(h)) continue;
                list.put(new JSONObject().put("name", pick(text, "names", NAMES[i])).put("at", day.at(h)).put("time", hm(h, text)));
            }
            out.put(list);
        }
        JSONObject data = new JSONObject().put("title", name + text.optString("sep", " · ") + text.optString("timesTitle", ""))
            .put("next", text.optString("next", "")).put("empty", text.optString("empty", "")).put("days", out);
        ctx.getSharedPreferences(PrayerWidget.PREFS, Context.MODE_PRIVATE).edit().putString(PrayerWidget.KEY, data.toString()).apply();
        PrayerWidget.refreshAll(ctx);
    }

    /** As js/astro.js fmtHM: 12-hour clock, the app's digits, its words for am and pm. */
    static String hm(double h, JSONObject text) {
        long mins = Math.round(PrayerMath.fix(h, 24) * 60) % 1440;
        long hh = mins / 60, mm = mins % 60;
        String digits = text.optString("digits", "");
        String t = String.format(Locale.ROOT, "%d:%02d", hh % 12 == 0 ? 12 : hh % 12, mm);
        if (digits.length() == 10) {
            StringBuilder b = new StringBuilder();
            for (char c : t.toCharArray()) b.append(c >= '0' && c <= '9' ? digits.charAt(c - '0') : c);
            t = b.toString();
        }
        return t + " " + text.optString(hh < 12 ? "am" : "pm", "");
    }
}
