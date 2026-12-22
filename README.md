# Show Up for Android

The whole [Show Up](https://github.com/rishiruben/pongal-boys-fitness) fitness competition
in one Android app. It shows the Show Up website full screen, and sends your daily step
totals and workouts from Health Connect about every 30 minutes, in the background.

It is a trimmed fork of [HC Webhook](https://github.com/mcnaveen/health-connect-webhook)
by MC.Naveen. See [NOTICE](NOTICE) for what changed.

## Install

1. On your Android phone, download `show-up.apk` from the
   [latest release](https://github.com/rishiruben/show-up-android/releases/latest).
2. Open it. Android asks once to allow installs from your browser; allow it and tap Install.
3. In your phone's browser, open the Show Up website, go to **Sync**, and tap **Open Show Up**.
   Check the name, tap **Continue**, and allow steps and workouts.

If you have version 1, install this over it. Syncing carries on, and step 3 signs you in once.

Every release is built and signed by the [Android Release workflow](.github/workflows/release.yml)
from the tagged commit, so the APK matches the source here. The signing certificate's
SHA-256 fingerprint is:

```
13:36:09:F8:44:73:06:E9:A0:98:39:54:D1:BD:71:DB:00:07:26:67:FA:00:28:0B:22:52:96:02:ED:8B:3E:6D
```

It never changes between releases; Android refuses an update signed by a different key.

## What it reads and sends

| Health Connect data | Sent |
| --- | --- |
| Steps | One total per day for the last 7 days |
| Exercise sessions | Type, title, start, end, length, origin app, record id |
| Distance | Only the distance inside each exercise session |

It cannot read anything else from Health Connect and cannot write to it. It sends your data
only to the Show Up site you sign in to, over HTTPS, and every link to another site opens in
your browser. It has no analytics, ads or crash reporting. Your sign-in and sync link stay in
app-private storage and are excluded from backups.

## Architecture

```
MainActivity (the website full screen, plus native screens to start, confirm and retry)
  showup://open?url=https://<host>/u/<token>  -> Links.fromOutside -> Account.open -> "Continue as NAME?"
              -> the session cookie goes to the web view, the sync link to Prefs
  Site (web view, one origin) <-> window.showUpApp <-> src/lib/app-bridge.ts on the website
SyncWorker (WorkManager, 30 min, network required)
  -> Sync.run -> HealthReader (steps by day, sessions, session distance)
              -> Payload.build (HC Webhook JSON) -> Http.post (HTTPS, no redirects)
```

## Build

```
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
```

Releases: bump `appVersionName` and `appVersionCode` in `app/build.gradle.kts`, commit,
then push a tag `v<appVersionName>`. The workflow needs four repository secrets:
`KEYSTORE_BASE64` (a PKCS#12 keystore, decoded to `app/release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## License

AGPL-3.0 with the additional terms in [LICENSE.ADDENDUM](LICENSE.ADDENDUM). The source of
every release is this repository.
