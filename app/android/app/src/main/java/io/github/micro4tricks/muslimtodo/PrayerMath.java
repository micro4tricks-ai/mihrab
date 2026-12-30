package io.github.micro4tricks.muslimtodo;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * The prayer times, worked out on the phone itself when the app is closed (AdhanPlan.java): the same
 * PrayTimes.org algorithm as js/astro.js, line for line, so both give the same minute. Plain Java with
 * no Android in it, so tools/test_prayer_math.mjs can compile and check it against the page's own.
 */
final class PrayerMath {

    private PrayerMath() {}

    /** Order of the arrays below. */
    static final String[] KEYS = { "fajr", "sunrise", "dhuhr", "asr", "sunset", "maghrib", "isha" };
    static final int FAJR = 0, SUNRISE = 1, DHUHR = 2, ASR = 3, SUNSET = 4, MAGHRIB = 5, ISHA = 6;
    /** The five prayers that are called, in the order of js/native.js. */
    static final int[] PRAYERS = { FAJR, DHUHR, ASR, MAGHRIB, ISHA };

    private static final double D2R = Math.PI / 180;
    private static double dsin(double d) { return Math.sin(d * D2R); }
    private static double dcos(double d) { return Math.cos(d * D2R); }
    private static double dtan(double d) { return Math.tan(d * D2R); }
    private static double darcsin(double x) { return Math.asin(x) / D2R; }
    private static double darccos(double x) { return Math.acos(x) / D2R; }
    private static double darctan2(double y, double x) { return Math.atan2(y, x) / D2R; }
    private static double darccot(double x) { return Math.atan(1 / x) / D2R; }
    static double fix(double a, double b) { a = a - b * Math.floor(a / b); return a < 0 ? a + b : a; }
    static boolean finite(double v) { return !Double.isNaN(v) && !Double.isInfinite(v); }

    static double julian(int y, int m, int d) {
        if (m <= 2) { y -= 1; m += 12; }
        double a = Math.floor(y / 100.0), b = 2 - a + Math.floor(a / 4);
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }

    /** { declination, equation of time } */
    private static double[] sunPos(double jd) {
        double dd = jd - 2451545.0;
        double g = fix(357.529 + 0.98560028 * dd, 360);
        double q = fix(280.459 + 0.98564736 * dd, 360);
        double l = fix(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g), 360);
        double e = 23.439 - 0.00000036 * dd;
        double ra = darctan2(dcos(e) * dsin(l), dcos(l)) / 15;
        return new double[] { darcsin(dsin(e) * dsin(l)), q / 15 - fix(ra, 24) };
    }

    /** A method of calculation: the angle of Fajr, and of Isha or else minutes after Maghrib. */
    static final class Method {
        final double fajr, isha, ishaMin;
        Method(double fajr, double isha, double ishaMin) { this.fajr = fajr; this.isha = isha; this.ishaMin = ishaMin; }
        boolean byMinutes() { return ishaMin > 0; }
    }

    /** Local clock hours (17.5 = 5:30 pm) for the local date, in the order of KEYS. */
    static double[] times(int y, int m, int d, double lat, double lon, double tzHours, Method method, double asrFactor) {
        final double jDate = julian(y, m, d) - lon / (15 * 24);
        double[] t = new double[7];
        t[FAJR] = angleTime(jDate, lat, method.fajr, 5 / 24.0, true);
        t[SUNRISE] = angleTime(jDate, lat, 0.833, 6 / 24.0, true);
        t[DHUHR] = midDay(jDate, 12 / 24.0);
        t[ASR] = asrTime(jDate, lat, asrFactor, 13 / 24.0);
        t[SUNSET] = angleTime(jDate, lat, 0.833, 18 / 24.0, false);
        t[ISHA] = method.byMinutes() ? Double.NaN : angleTime(jDate, lat, method.isha, 18 / 24.0, false);
        // High latitudes (AngleBased), as js/astro.js.
        double night = fix(t[SUNRISE] - t[SUNSET], 24);
        if (!finite(t[FAJR]) || fix(t[SUNRISE] - t[FAJR], 24) > method.fajr / 60 * night) t[FAJR] = t[SUNRISE] - method.fajr / 60 * night;
        if (!method.byMinutes() && (!finite(t[ISHA]) || fix(t[ISHA] - t[SUNSET], 24) > method.isha / 60 * night)) t[ISHA] = t[SUNSET] + method.isha / 60 * night;
        double adj = tzHours - lon / 15;
        for (int i = 0; i < 7; i++) t[i] += adj;
        t[DHUHR] += 1 / 60.0;
        t[MAGHRIB] = t[SUNSET];
        if (method.byMinutes()) t[ISHA] = t[SUNSET] + method.ishaMin / 60;
        return t;
    }

    private static double midDay(double jDate, double t) { return fix(12 - sunPos(jDate + t)[1], 24); }

    private static double angleTime(double jDate, double lat, double angle, double t, boolean ccw) {
        double decl = sunPos(jDate + t)[0];
        double tt = darccos((-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat))) / 15;
        return midDay(jDate, t) + (ccw ? -tt : tt);
    }

    private static double asrTime(double jDate, double lat, double factor, double t) {
        double decl = sunPos(jDate + t)[0];
        return angleTime(jDate, lat, -darccot(factor + dtan(Math.abs(lat - decl))), t, false);
    }

    /** One calendar date at the place: its noon as an instant, and its times (local hours, the user's minutes added). */
    static final class Day {
        final long noon;
        final double[] hours;
        Day(long noon, double[] hours) { this.noon = noon; this.hours = hours; }
        /** The instant of that local hour, to the minute (as js/native-plan-core.js `at`). */
        long at(double h) { return Math.round((noon + (h - 12) * 3600e3) / 60000.0) * 60000L; }
    }

    /**
     * The `count` calendar dates from the date at the place when `now` is read. `offsets` holds the
     * user's minutes for each of KEYS (0 for none). Each date uses the offset of the zone at its own noon.
     */
    static Day[] days(double lat, double lon, String tz, long now, int count, Method method, double asr, double[] offsets) {
        // java.util, not java.time: the app runs from Android 7, which has no java.time.
        TimeZone zone = TimeZone.getTimeZone(tz);
        Calendar here = new GregorianCalendar(zone);
        here.setTimeInMillis(now);
        int y0 = here.get(Calendar.YEAR), m0 = here.get(Calendar.MONTH), d0 = here.get(Calendar.DAY_OF_MONTH);
        Day[] out = new Day[count];
        for (int i = 0; i < count; i++) {
            Calendar c = new GregorianCalendar(zone);
            c.clear();
            c.set(y0, m0, d0 + i, 12, 0, 0); // lenient: the day carries into the next month
            long noon = c.getTimeInMillis();
            double tzHours = zone.getOffset(noon) / 3600000.0;
            double[] h = times(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), lat, lon, tzHours, method, asr);
            if (offsets != null) for (int k = 0; k < h.length && k < offsets.length; k++) if (offsets[k] != 0 && finite(h[k])) h[k] += offsets[k] / 60;
            out[i] = new Day(noon, h);
        }
        return out;
    }

    /** One alert to book: the adhan (or the chime), the minutes before, or the iqamah. */
    static final class Alert {
        static final int DUE = 0, SOON = 1, IQAMAH = 2;
        final long at; final int id, prayer, what; final String sound;
        Alert(long at, int id, int prayer, int what, String sound) { this.at = at; this.id = id; this.prayer = prayer; this.what = what; this.sound = sound; }
        /** The adhan is played; everything else is a notice. */
        boolean adhan() { return what == DUE && sound != null; }
    }

    /**
     * The alerts of js/native.js plan(), by the same rules: for each prayer still ahead the adhan (its
     * sound; the chime makes it a notice), the notice `before` minutes earlier, and the iqamah after
     * `iqamah[i]` minutes (one per prayer of PRAYERS). Ids as there: 1000 + day * 20 + prayer * 3.
     */
    static ArrayList<Alert> alerts(Day[] days, long now, int before, String sound, String fajrSound, int[] iqamah) {
        ArrayList<Alert> out = new ArrayList<>();
        for (int d = 0; d < days.length; d++) {
            for (int i = 0; i < PRAYERS.length; i++) {
                double h = days[d].hours[PRAYERS[i]];
                if (!finite(h)) continue;
                long at = days[d].at(h);
                int id = 1000 + d * 20 + i * 3;
                String snd = i == 0 && fajrSound != null && !fajrSound.isEmpty() ? fajrSound : sound;
                if (at > now + 5000) out.add(new Alert(at, id, i, Alert.DUE, "chime".equals(snd) ? null : snd));
                long early = at - before * 60000L;
                if (before > 0 && early > now + 5000) out.add(new Alert(early, id + 1, i, Alert.SOON, null));
                long iq = at + iqamah[i] * 60000L;
                if (iqamah[i] > 0 && iq > now + 5000) out.add(new Alert(iq, id + 2, i, Alert.IQAMAH, null));
            }
        }
        return out;
    }

    /** Kilometres between two points (as js/astro.js `km`). */
    static double km(double lat1, double lon1, double lat2, double lon2) {
        double a = Math.pow(dsin((lat2 - lat1) / 2), 2) + dcos(lat1) * dcos(lat2) * Math.pow(dsin((lon2 - lon1) / 2), 2);
        return 12742 * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Index of the nearest of the cities ([lat, lon] pairs), by the measure of js/astro.js `nearest`. */
    static int nearest(double[][] cities, double lat, double lon) {
        int best = -1;
        double bestD = 0;
        for (int i = 0; i < cities.length; i++) {
            double dist = Math.hypot(cities[i][0] - lat, (cities[i][1] - lon) * Math.cos(lat * D2R));
            if (best < 0 || dist < bestD) { best = i; bestD = dist; }
        }
        return best;
    }
}
