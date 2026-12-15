# Show Up for Android

Show Up sends your daily step totals and workouts from Android Health Connect to your
[Show Up](https://github.com/rishiruben/pongal-boys-fitness) fitness competition, about
every 30 minutes, in the background.

It is a trimmed fork of [HC Webhook](https://github.com/mcnaveen/health-connect-webhook)
by MC.Naveen. See [NOTICE](NOTICE) for what changed.

## Install

1. On your Android phone, download `show-up.apk` from the
   [latest release](https://github.com/rishiruben/show-up-android/releases/latest).
2. Open it. Android asks once to allow installs from your browser; allow it and tap Install.
3. Open the Show Up website, go to **Sync**, and tap **Connect phone**. Then tap **Allow access**.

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

It cannot read anything else and cannot write to Health Connect. It talks to exactly one
HTTPS address, the sync link you connect, and has no analytics, ads or crash reporting.
The link is stored in app-private storage and excluded from backups.

## Architecture

```
MainActivity (Compose, one screen)
  showup://connect?url=https://<host>/api/ingest/<token>  -> SyncUrl.validate -> confirm -> Prefs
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
