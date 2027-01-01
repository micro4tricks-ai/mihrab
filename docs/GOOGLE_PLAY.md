# Google Play: the answers for each form

The Play build is the `play` flavour (`app/android/app/build.gradle`, `src/play/AndroidManifest.xml`):
no self-update (Play updates it), no direct battery-optimisation request, and `SCHEDULE_EXACT_ALARM`
instead of `USE_EXACT_ALARM`. Every `v*` release attaches the signed bundle `Mihrab-Google-Play.aab`
to the GitHub release, next to the website APK.

## 1. Create the app

| Field | Answer |
|---|---|
| App name | محراب - Mihrab |
| Default language | Arabic – ar |
| App or game | App |
| Free or paid | Free |
| Package name (from the first upload) | `io.github.micro4tricks.muslimtodo` |

## 2. App signing — keep the same key

Choose **"Use a different key" → "Export and upload a key from Java keystore"**. Play shows an
*encryption public key* to download: save it to the Desktop as `play-encryption-key.pem` and say so.
The maintainer's helper then runs Google's `pepk.jar` on the existing keystore
(`muslim-todo-keystore\`, alias `muslimtodo`) and leaves `play-key.zip` on the Desktop to upload.
Same key on Play and on the website means people can move between the two without reinstalling.
**Never let Play generate a new key, and never create a new keystore.**

## 3. App content (Policy → App content)

| Form | Answer |
|---|---|
| Privacy policy | `https://micro4tricks-ai.github.io/mihrab/privacy.html` |
| Ads | No, the app has no ads |
| App access | All functionality is available without special access (sign-in is optional, only for sync) |
| Content rating (IARC) | Category: Reference, news or educational. Violence, sex, language, drugs, gambling: No. User interaction: users can share a display name inside a group khatma (yes to "users can interact"), no chat, no location sharing with other users, no purchases |
| Target audience | 13–15, 16–17, 18 and over (not under 13 — avoids the Families programme) |
| News app | No |
| Government app | No |
| Financial features | None (the zakat calculator only does arithmetic) |
| Health | None |
| Data safety | see below |
| Foreground service | Media playback — "Plays the adhan at prayer time and Quran radio/recitations the user starts, with the screen off." Video: start a radio, lock the phone, show the notification controls |
| Exact alarm | Uses `SCHEDULE_EXACT_ALARM` (granted by the user from Settings › Adhan); no declaration form is needed for it |
| Location with the app closed | The Play build asks for `ACCESS_BACKGROUND_LOCATION`, only when the user turns on "the location with the app closed", so Google wants a declaration: "Prayer times and the adhan follow the phone on a journey, also when the app is not opened. Read on the phone, sent to no one." Video: Settings › Location and prayer times, turn the option on, show the explanation and Android's own permission screen |

### Data safety

- Does the app collect or share user data? **Yes, collects** (only when the user signs in). **Shares: No.**
- Is all data encrypted in transit? **Yes.**
- Can users request deletion? **Yes** — in the app (Settings › Account › Delete my account) and at
  `https://micro4tricks-ai.github.io/mihrab/privacy.html#delete`.

| Data type | Collected | Optional? | Purpose |
|---|---|---|---|
| Personal info → Email address | Yes | Optional (sign-in only) | Account management |
| Personal info → Name | Yes | Optional (display name in a group khatma or challenge) | App functionality |
| App activity → Other user-generated content (tasks, notes, habits, reminders, review cards, focus log, prayer and fasting logs, memorisation, bookmarks, highlights, settings) | Yes | Optional (sync) | App functionality |
| Location → Approximate location (the synced settings hold the chosen city, or the listed city nearest to the phone after "Use my current location") | Yes | Optional (sync) | App functionality |
| Location → Precise location | **Yes, but not stored** — only when the user uses "Nearby mosques", sent to public servers that search OpenStreetMap data; mark "processed ephemerally" | Optional | App functionality |

Everything else (financial info, health, messages, photos, contacts, identifiers, analytics, crash logs): **No**.

To decide before sending the form: Google's list also has "Personal info → Political or religious beliefs".
The prayer and fasting logs that sync stores may belong there too.

Financial info is "No" from version 3.1.3: until 3.1.2 the amounts typed in the zakat calculator were synced, so
upload 3.1.3 or later with these answers.

If what sync stores changes (`SETTINGS_KEYS` in `js/sync.js`), change this table and `privacy.html` with it.

## 4. Store listing

Texts: `fastlane/metadata/android/ar/` and `en-US/` (title, short and full description).
Graphics: icon 512×512, feature graphic 1024×500, at least 2 phone screenshots (`docs/screens/`).
Category: **Lifestyle** (or Books & Reference). Contact email: micro4tricks@gmail.com.

## 5. Closed testing (new personal accounts)

1. Testing → Closed testing → create a track, upload `Mihrab-Google-Play.aab` from the latest release.
2. Testers: an email list of **at least 12 Google accounts** (family and friends).
3. Send them the opt-in link; each one taps "Become a tester", installs from Play, and **keeps it
   installed for 14 days in a row**.
4. After 14 days: Dashboard → **Apply for production**, answer the questions about the test.

## 6. Production and later updates

After approval: Production → create a release → the same AAB. Later versions: each `v*` release
attaches a new AAB; upload it to Production (this can be automated with a Play service account later).
