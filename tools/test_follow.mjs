// The prayer times follow the device (js/astro.js): the place found on the device is kept on the
// device only, a small wander of the GPS changes nothing, a real move or a new time zone changes the
// times at once, and a city chosen far from home is never overridden.
// Run: node --test tools/test_follow.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const ASTRO = readFileSync(new URL('../js/astro.js', import.meta.url), 'utf8');

// astro.js in a page of its own: `zone` is the device's time zone, `fix` the device's answer to
// "where am I" (null: no answer), `perm` the browser's word on the permission.
function page({ store = {}, zone = 'Asia/Riyadh', perm = 'granted' } = {}) {
  const d = new Proxy(function () {}, { get: (t, k) => (k === 'hidden' ? true : k === Symbol.toPrimitive ? () => '' : d), set: () => true, apply: () => d });
  const env = { zone, fix: null, events: 0, store };
  // Intl.DateTimeFormat as the browser's, callable with or without `new`, with the device's own zone.
  function DTF(loc, opt) {
    const f = new Intl.DateTimeFormat(loc, opt), own = !(opt && opt.timeZone);
    return new Proxy(f, { get: (t, k) => (k === 'resolvedOptions' ? () => Object.assign(t.resolvedOptions(), own ? { timeZone: env.zone } : {}) : typeof t[k] === 'function' ? t[k].bind(t) : t[k]) });
  }
  const intl = Object.create(Intl, { DateTimeFormat: { value: DTF } });
  const ctx = {
    Intl: intl, Date, Math, JSON, Number, String, Object, Array, Proxy, Promise, CustomEvent: class { constructor(n) { this.type = n; } },
    console, setInterval() {}, setTimeout() {},
    addEventListener() {}, dispatchEvent: (e) => { if (e.type === 'noon-place') env.events++; },
    document: { getElementById: () => d, createElement: () => d, addEventListener() {}, documentElement: d, hidden: true },
    localStorage: { getItem: (k) => store[k] ?? null, setItem: (k, v) => { store[k] = v; } },
    navigator: {
      permissions: { query: async () => ({ state: perm }) },
      geolocation: { getCurrentPosition: (ok, bad) => {
        const answer = () => (env.fix ? ok({ coords: { latitude: env.fix[0], longitude: env.fix[1], accuracy: env.fix[2] || 30 } }) : bad({ code: 2 }));
        if (env.hold) env.release = answer; else answer();
      } }
    }
  };
  ctx.window = ctx;
  ctx.noonI18n = { t: (s) => s, num: String, tp: (a, s) => s, dur: (h, m) => `${h}:${m}`, days: String, isEn: false, hijriLocale: 'ar-SA-u-ca-islamic-umalqura', locale: 'ar' };
  vm.runInNewContext(ASTRO, ctx);
  env.A = ctx.noonAstro;
  env.place = () => env.A.snapshot(Date.now()).place;
  return env;
}
const RIYADH = [24.7136, 46.6753], JEDDAH = [21.4858, 39.1925];
const fromGps = (lat, lon, tz = 'Asia/Riyadh') => ({ 'noon-sweep-place': JSON.stringify({ country: 'SA', city: 2, method: '', asr: 1, custom: { name: 'موقعي (قرب الرياض)', near: 'الرياض', lat, lon, tz } }) });

test('a place found on the device follows it: a wander of the GPS changes nothing, a journey changes the times', async () => {
  const p = page({ store: fromGps(...RIYADH) });
  // The exact spot an older version put in the synced place moved to this device; the synced place keeps the city.
  const synced = p.store['noon-sweep-place'];
  assert.equal(JSON.parse(synced).custom, null);
  assert.equal(JSON.parse(p.store['noon-here']).lat, RIYADH[0]);
  assert.ok(p.place().auto && p.place().name.includes('الرياض'), p.place().name);
  const fajrRiyadh = p.A.snapshot(Date.now()).today.fajr;
  p.fix = [RIYADH[0] + 0.01, RIYADH[1]]; // about a kilometre
  await p.A._follow.follow();
  p.fix = [RIYADH[0] + 0.02, RIYADH[1] + 0.01];
  await p.A._follow.follow();
  assert.equal(p.events, 0, 'one or two kilometres is the GPS wandering: nothing changes');
  p.fix = [RIYADH[0] + 0.07, RIYADH[1], 10000]; // eight kilometres, but read from the Wi-Fi to within ten
  await p.A._follow.follow();
  assert.equal(p.events, 0, 'a move smaller than the fix is good for changes nothing');
  p.fix = JEDDAH;
  await p.A._follow.follow();
  assert.equal(p.events, 1, 'Riyadh to Jeddah changes the place');
  assert.ok(Math.abs(p.place().lat - JEDDAH[0]) < 1e-9 && p.place().name.includes('جدة'), p.place().name);
  const fajrJeddah = p.A.snapshot(Date.now()).today.fajr;
  assert.ok((fajrJeddah - fajrRiyadh) * 60 > 20, `Fajr in Jeddah is later than in Riyadh (${(fajrJeddah - fajrRiyadh) * 60} minutes)`);
  assert.equal(p.store['noon-sweep-place'], synced, 'the synced place is untouched: the computer at home stays where it is');
  assert.ok(!/21\.48|39\.19/.test(p.store['noon-sweep-place']), 'no coordinates in the synced place');
  assert.equal(JSON.parse(p.store['noon-here']).country, 'SA');
});

test('the city a search outside is given is the listed one, never the exact spot', async () => {
  const p = page({ store: fromGps(RIYADH[0] + 0.21, RIYADH[1] - 0.17) }); // some thirty kilometres from the centre
  assert.ok(Math.abs(p.place().lat - RIYADH[0] - 0.21) < 1e-9, 'the times are worked out for the exact spot');
  assert.deepEqual([p.A.city().lat, p.A.city().lon], RIYADH);
  p.fix = [JEDDAH[0] + 0.1, JEDDAH[1]];
  await p.A._follow.follow();
  assert.deepEqual([p.A.city().lat, p.A.city().lon], JEDDAH, 'on a journey, the listed city nearest to it');
  const chosen = page({ store: { 'noon-sweep-place': JSON.stringify({ country: 'EG', city: 0, method: '', asr: 1, custom: null }) } });
  assert.deepEqual([chosen.A.city().lat, chosen.A.city().lon], [chosen.place().lat, chosen.place().lon], 'a city chosen by hand');
});

test('a new time zone with no fix to be had: the first city of that zone stands in (a flight)', async () => {
  const p = page({ store: fromGps(...RIYADH) });
  p.fix = RIYADH;
  await p.A._follow.follow();
  p.zone = 'Africa/Cairo';
  p.fix = null;
  await p.A._follow.follow();
  assert.equal(p.place().tz, 'Africa/Cairo');
  assert.ok(p.place().name.includes('القاهرة'), p.place().name);
  assert.equal(p.A.planInput().place.country, 'EG');
});

test('a city chosen by hand in another time zone is never overridden', async () => {
  const p = page({ store: { 'noon-sweep-place': JSON.stringify({ country: 'SA', city: 0, method: '', asr: 1, custom: null }) }, zone: 'Europe/London' });
  p.fix = [51.5074, -0.1278];
  await p.A._follow.follow();
  assert.equal(p.events, 0);
  assert.equal(p.place().tz, 'Asia/Riyadh');
  assert.equal(JSON.parse(p.store['noon-here'] || '{"auto":false}').auto, false);
});

test('a city chosen by hand, even in the device\'s own zone, stays until following is turned on', async () => {
  const store = { 'noon-sweep-place': JSON.stringify({ country: 'SA', city: 0, method: '', asr: 1, custom: null }) }; // Makkah
  const kept = page({ store: { ...store } });
  kept.fix = JEDDAH;
  await kept.A._follow.follow();
  assert.equal(kept.events, 0, 'someone in Jeddah who chose Makkah keeps Makkah');
  assert.ok(kept.place().name.includes('مكة'));
  // The switch turned on: the device is followed, without a question where the permission is not known.
  const asked = page({ store: { ...store, 'noon-here': JSON.stringify({ auto: true }) }, perm: 'prompt' });
  asked.fix = JEDDAH;
  await asked.A._follow.follow();
  assert.equal(asked.events, 0, 'the permission was not given: nothing is asked, nothing moves');
  const p = page({ store: { ...store, 'noon-here': JSON.stringify({ auto: true }) } });
  p.fix = JEDDAH;
  await p.A._follow.follow();
  assert.equal(p.events, 1);
  assert.ok(p.place().name.includes('جدة'));
});

test('an answer that comes after a city was chosen by hand is dropped', async () => {
  const p = page({ store: fromGps(...RIYADH) });
  p.fix = JEDDAH;
  p.hold = true; // the device takes its time
  const going = p.A._follow.follow();
  await new Promise((r) => setImmediate(r));
  p.A._follow.here().auto = false; // the person picks a city meanwhile
  p.release();
  await going;
  assert.equal(p.events, 0);
  assert.equal(p.A._follow.here().auto, false);
});

test('the method chosen by hand is kept on a journey; otherwise the new country\'s method is used', async () => {
  const chosen = page({ store: { 'noon-sweep-place': JSON.stringify({ country: 'SA', city: 2, method: 'mwl', asr: 1, custom: { near: 'الرياض', lat: RIYADH[0], lon: RIYADH[1], tz: 'Asia/Riyadh' } }) } });
  chosen.fix = [30.0444, 31.2357];
  chosen.zone = 'Africa/Cairo';
  await chosen.A._follow.follow();
  assert.equal(chosen.place().methodKey, 'mwl');
  const auto = page({ store: fromGps(...RIYADH) });
  auto.fix = [30.0444, 31.2357];
  auto.zone = 'Africa/Cairo';
  await auto.A._follow.follow();
  assert.equal(auto.place().methodKey, 'egypt');
});

test('the exact spot an older version synced is cleaned as an edit, so it replaces the account\'s copy', () => {
  const store = fromGps(...RIYADH);
  store['noon-sweep-sync-meta'] = JSON.stringify({ ts: { 'noon-sweep-place': 1000 }, base: {}, tombs: {}, agreed: { 'noon-sweep-place': store['noon-sweep-place'] } });
  store['noon-sweep-sync-backup'] = JSON.stringify({ values: { 'noon-sweep-place': store['noon-sweep-place'] } });
  const before = Date.now();
  page({ store });
  assert.ok(JSON.parse(store['noon-sweep-sync-meta']).ts['noon-sweep-place'] >= before, 'stamped as a new edit');
  assert.equal(JSON.parse(store['noon-sweep-place']).custom, null);
  assert.equal(JSON.parse(JSON.parse(store['noon-sweep-sync-backup']).values['noon-sweep-place']).custom, null);
  assert.ok(!/24\.71|46\.67/.test(store['noon-sweep-place'] + store['noon-sweep-sync-backup'] + store['noon-sweep-sync-meta']));
});

test('another account\'s data kept on the device loses its coordinates even when this place has none', () => {
  const store = { 'noon-sweep-place': JSON.stringify({ country: 'SA', city: 2, method: '', asr: 1, custom: null }) };
  store['noon-sweep-sync-backup'] = JSON.stringify({ values: { 'noon-sweep-place': fromGps(...RIYADH)['noon-sweep-place'] } });
  page({ store });
  assert.ok(!/24\.71|46\.67/.test(store['noon-sweep-sync-backup']));
});
