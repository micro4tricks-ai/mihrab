package io.github.micro4tricks.muslimtodo;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Runs PrayerMath (the phone's own copy of the prayer times) for tools/test_prayer_math.mjs.
 * Each input line: lat lon tz now count fajr isha ishaMin asr, seven offsets in minutes, then
 * before sound fajrSound (- for none) and the five iqamah minutes.
 * Each output line: the instants of the five prayers of each date | each date's seven hours |
 * the alerts as at:kind:id:sound, sorted.
 */
public final class PrayerMathCheck {
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        StringBuilder out = new StringBuilder();
        for (String line; (line = in.readLine()) != null; ) {
            line = line.trim();
            if (line.isEmpty()) continue;
            String[] f = line.split(" ");
            double[] off = new double[7];
            for (int i = 0; i < 7; i++) off[i] = Double.parseDouble(f[9 + i]);
            PrayerMath.Day[] days = PrayerMath.days(Double.parseDouble(f[0]), Double.parseDouble(f[1]), f[2], Long.parseLong(f[3]),
                Integer.parseInt(f[4]), new PrayerMath.Method(Double.parseDouble(f[5]), Double.parseDouble(f[6]), Double.parseDouble(f[7])),
                Double.parseDouble(f[8]), off);
            StringBuilder ats = new StringBuilder(), hours = new StringBuilder();
            for (PrayerMath.Day d : days) {
                for (int k : PrayerMath.PRAYERS) ats.append(d.at(d.hours[k])).append(' ');
                for (double h : d.hours) hours.append(String.format(java.util.Locale.ROOT, "%.9f", h)).append(' ');
            }
            int[] iq = new int[5];
            for (int i = 0; i < 5; i++) iq[i] = Integer.parseInt(f[19 + i]);
            java.util.ArrayList<String> alerts = new java.util.ArrayList<>();
            for (PrayerMath.Alert a : PrayerMath.alerts(days, Long.parseLong(f[3]), Integer.parseInt(f[16]), f[17], "-".equals(f[18]) ? "" : f[18], iq)) {
                alerts.add(a.at + ":" + (a.adhan() ? "adhan" : "note") + ":" + (a.adhan() ? "-" : String.valueOf(a.id)) + ":" + (a.adhan() ? "adhan_" + a.sound : "-"));
            }
            java.util.Collections.sort(alerts);
            out.append(ats.toString().trim()).append('|').append(hours.toString().trim()).append('|').append(String.join(" ", alerts)).append('\n');
        }
        System.out.print(out);
    }
}
