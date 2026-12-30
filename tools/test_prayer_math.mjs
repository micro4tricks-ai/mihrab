// The phone works out the prayer times itself when the app is closed (PrayerMath.java, for
// AdhanPlan.java). These tests run that Java beside js/astro.js and js/native-plan-core.js and ask
// for the same minute everywhere: cities north and south, both clock changes, every method, both Asr
// rules, the user's own minutes. Needs a Java compiler (javac on PATH, or JAVA_HOME, or MIHRAB_JDK);
// without one the test is skipped and says so.
// Run: node --test tools/test_prayer_math.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, mkdtempSync, existsSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import path from 'node:path';
import vm from 'node:vm';

const here = (f) => new URL(f, import.meta.url);
const ASTRO = readFileSync(here('../js/astro.js'), 'utf8');
const CORE = readFileSync(here('../js/native-plan-core.js'), 'utf8');
const NATIVE = readFileSync(here('../js/native.js'), 'utf8');
const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1')), '..');
const SRC = path.join(ROOT, 'app/android/app/src/main/java/io/github/micro4tricks/muslimtodo/PrayerMath.java');
const CHECK = path.join(ROOT, 'tools/PrayerMathCheck.java');

function jdk() {
  const exe = process.platform === 'win32' ? '.exe' : '';
  for (const home of [process.env.MIHRAB_JDK, process.env.JAVA_HOME].filter(Boolean)) {
    if (existsSync(path.join(home, 'bin', 'javac' + exe))) return { javac: path.join(home, 'bin', 'javac' + exe), java: path.join(home, 'bin', 'java' + exe) };
  }
  try { execFileSync('javac', ['-version'], { stdio: 'ignore' }); return { javac: 'javac', java: 'java' }; } catch (_) { return null; }
}
const J = jdk();

// The page, with its place set, the DOM stubbed and the clock stopped at `now`; with `alerts`, also
// js/native.js as in the app, its alarm clock recording what it is given.
function astro(place, now, alerts) {
  const d = new Proxy(function () {}, { get: (t, k) => (k === 'hidden' ? true : k === Symbol.toPrimitive ? () => '' : d), set: () => true, apply: () => d });
  const store = { 'noon-sweep-place': JSON.stringify(place), 'noon-here': JSON.stringify({ auto: false }) };
  class FixedDate extends Date { constructor(...a) { if (a.length) super(...a); else super(now); } static now() { return now; } }
  const ctx = {
    Intl, Date: FixedDate, Math, JSON, Number, String, Object, Array, Proxy, Promise, CustomEvent: class {},
    console: { error() {}, log() {} }, setInterval() {}, setTimeout() {}, addEventListener() {}, dispatchEvent() {},
    document: { getElementById: () => d, createElement: () => d, addEventListener() {}, documentElement: d, hidden: true },
    localStorage: { getItem: (k) => store[k] ?? null, setItem: (k, v) => { store[k] = v; } }, navigator: {}
  };
  ctx.window = ctx;
  ctx.noonI18n = { t: (s) => s, num: String, tp: (a, s) => s, dur: (h, m) => `${h}:${m}`, days: String, isEn: false, hijriLocale: 'ar-SA-u-ca-islamic-umalqura', locale: 'ar' };
  ctx.noonUI = { T: (s) => s, I: { num: String, sep: ' · ' }, load: (k, def) => (k === 'noon-sweep-prayer-alerts' && alerts ? alerts : def) };
  const listen = () => Promise.resolve({ remove() {} });
  ctx.booked = null;
  ctx.Capacitor = { isNativePlatform: () => true, Plugins: {
    LocalNotifications: {
      deleteChannel: async () => {}, createChannel: async () => {}, registerActionTypes: async () => {}, addListener: listen,
      checkPermissions: async () => ({ display: 'granted' }), requestPermissions: async () => ({ display: 'granted' }),
      getPending: async () => ({ notifications: [] }), cancel: async () => {}, schedule: async () => {}
    },
    Adhan: { schedule: async ({ items }) => { ctx.booked = JSON.parse(items); }, addListener: listen }
  } };
  vm.runInNewContext(ASTRO, ctx);
  vm.runInNewContext(CORE, ctx);
  if (alerts) vm.runInNewContext(NATIVE, ctx);
  return ctx;
}

const KEYS = ['fajr', 'sunrise', 'dhuhr', 'asr', 'sunset', 'maghrib', 'isha'];
const PRAYERS = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'];
const DAYS = 7;
const CASES = [];
const ALERTS = [
  { before: 10, sound: 'madinah', fajrSound: '', iqamah: 0 },
  { before: 15, sound: 'chime', fajrSound: 'fakhri', iqamah: 12, iqamahBy: { fajr: 20, maghrib: 5 } },
  { before: 0, sound: 'azeez', fajrSound: '', iqamah: 0, iqamahBy: { isha: 15 } }
];
const add = (name, lat, lon, tz, iso, method, asr = 1, offsets = {}) => CASES.push({ name, lat, lon, tz, now: Date.parse(iso), method, asr, offsets, alerts: ALERTS[CASES.length % ALERTS.length] });
add('Riyadh', 24.7136, 46.6753, 'Asia/Riyadh', '2026-12-30T19:00:00Z', 'ummalqura');
add('Jeddah, Hanafi Asr', 21.4858, 39.1925, 'Asia/Riyadh', '2027-06-21T02:10:00Z', 'ummalqura', 2);
add('Cairo, the night the clock goes forward', 30.0444, 31.2357, 'Africa/Cairo', '2027-04-29T20:00:00Z', 'egypt');
add('Cairo, the clock goes back', 30.0444, 31.2357, 'Africa/Cairo', '2027-10-28T18:00:00Z', 'egypt', 1, { fajr: 2, isha: -3 });
add('London in midsummer (high latitude)', 51.5074, -0.1278, 'Europe/London', '2027-06-18T12:00:00Z', 'mwl');
add('London, clock change', 51.5074, -0.1278, 'Europe/London', '2027-03-27T21:00:00Z', 'mwl');
add('Oslo in June (no true night)', 59.9139, 10.7522, 'Europe/Oslo', '2027-06-20T10:00:00Z', 'isna');
add('Sydney (south, its own clock change)', -33.8688, 151.2093, 'Australia/Sydney', '2027-04-02T03:00:00Z', 'mwl');
add('Dubai', 25.2048, 55.2708, 'Asia/Dubai', '2027-01-15T05:00:00Z', 'dubai', 1, { dhuhr: 4, maghrib: 3, asr: -2 });
add('Doha (Isha by minutes)', 25.2854, 51.531, 'Asia/Qatar', '2027-09-01T00:00:00Z', 'qatar');
add('Jakarta', -6.2088, 106.8456, 'Asia/Jakarta', '2027-02-10T23:00:00Z', 'singapore');
add('Karachi', 24.8607, 67.0011, 'Asia/Karachi', '2027-03-21T13:00:00Z', 'karachi', 2);
add('Los Angeles', 34.0522, -118.2437, 'America/Los_Angeles', '2027-11-06T20:00:00Z', 'isna');
add('Rabat', 34.0209, -6.8416, 'Africa/Casablanca', '2027-05-05T05:00:00Z', 'morocco');
add('Istanbul', 41.0082, 28.9784, 'Europe/Istanbul', '2027-12-21T09:00:00Z', 'turkey');
add('Kuwait', 29.3759, 47.9774, 'Asia/Kuwait', '2027-08-08T08:00:00Z', 'kuwait');
add('Algiers', 36.7538, 3.0588, 'Africa/Algiers', '2027-07-01T12:00:00Z', 'algeria');

test('the phone works out the same times and the same alerts as the page, to the minute', { skip: J ? false : 'no Java compiler found (set MIHRAB_JDK)' }, async () => {
  const out = mkdtempSync(path.join(tmpdir(), 'pmath-'));
  execFileSync(J.javac, ['-encoding', 'UTF-8', '-d', out, SRC, CHECK], { stdio: 'inherit' });
  const lines = [], want = [];
  for (const c of CASES) {
    const ctx = astro({ country: 'SA', city: 0, method: c.method, asr: c.asr, offsets: c.offsets, custom: { name: c.name, lat: c.lat, lon: c.lon, tz: c.tz } }, c.now);
    const M = ctx.noonAstro.planInput().methods[c.method];
    const days = ctx.noonNativePlanCore.days(ctx.noonAstro, c.now, DAYS);
    // What js/native.js books in the app for the same place and settings.
    const app = astro({ country: 'SA', city: 0, method: c.method, asr: c.asr, offsets: c.offsets, custom: { name: c.name, lat: c.lat, lon: c.lon, tz: c.tz } }, c.now,
      Object.assign({ enabled: true, notify: true }, c.alerts));
    for (let k = 0; k < 50 && !app.booked; k++) await new Promise((r) => setImmediate(r));
    assert.ok(app.booked, `${c.name}: native.js booked nothing`);
    const alerts = app.booked.map((x) => `${x.at}:${x.kind === 'note' ? 'note' : 'adhan'}:${x.kind === 'note' ? x.id : '-'}:${x.kind === 'note' ? '-' : x.sound}`).sort();
    want.push({ ats: days.flatMap((d) => PRAYERS.map((k) => d.at(d.today[k]))), hours: days.flatMap((d) => KEYS.map((k) => d.today[k])), alerts });
    const iq = PRAYERS.map((k) => (c.alerts.iqamahBy && Number.isFinite(c.alerts.iqamahBy[k]) ? c.alerts.iqamahBy[k] : c.alerts.iqamah || 0));
    lines.push([c.lat, c.lon, c.tz, c.now, DAYS, M.fajr, M.isha || 0, M.ishaMin || 0, c.asr, ...KEYS.map((k) => (k === 'sunset' ? 0 : c.offsets[k] || 0)),
      c.alerts.before, c.alerts.sound, c.alerts.fajrSound || '-', ...iq].join(' '));
  }
  const got = execFileSync(J.java, ['-cp', out, 'io.github.micro4tricks.muslimtodo.PrayerMathCheck'], { input: lines.join('\n') + '\n', encoding: 'utf8' }).trim().split('\n');
  assert.equal(got.length, CASES.length);
  CASES.forEach((c, i) => {
    const [ats, hours, alerts] = got[i].split('|');
    assert.deepEqual(alerts.split(' ').filter(Boolean), [...want[i].alerts], `${c.name}: the alerts booked`);
    ats.split(' ').map(Number).forEach((t, j) => assert.equal(t, want[i].ats[j], `${c.name}: ${PRAYERS[j % 5]} of day ${Math.floor(j / 5)}: ${new Date(t).toISOString()} vs ${new Date(want[i].ats[j]).toISOString()}`));
    hours.split(' ').map(Number).forEach((h, j) => assert.ok(Math.abs(h - want[i].hours[j]) < 1e-6, `${c.name}: ${KEYS[j % 7]} of day ${Math.floor(j / 7)}: ${h} vs ${want[i].hours[j]}`));
  });
});
