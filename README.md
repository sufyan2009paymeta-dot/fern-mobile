# Fern for Android

تطبيق أندرويد ديال Fern: واجهة مصممة للهاتف، تسجيل الدخول بحساب جوجل، واستيراد نسخة Fern الاحتياطية.

Fern as a real Android app: a phone-designed interface, native Google sign-in, and the full Fern web app one tap away.

## What is in here

```
app/src/main/assets/mobile/index.html   the phone UI (Today, Inbox, Lists, Habits, Focus, Countdowns, Settings)
app/src/main/java/com/sufyan/fern/      the Android shell
  MainActivity.kt                       WebView, phone mode / web mode, downloads, file picker
  GoogleAuth.kt                         native Google sign-in (Android Credential Manager)
  FernBackup.kt                         reads a fern-backup-*.db file into the phone UI
.github/workflows/build-apk.yml         builds the APK and publishes it as a release
fern-release.jks                        development signing key (see below)
```

## Build an APK

Push to `main`, or run the workflow by hand: **Actions → Build Fern APK → Run workflow**.
When it finishes, the APK is attached to a release on this repo:

`https://github.com/<you>/fern-mobile/releases/latest`

Download `fern-<date>.apk` on the phone and install it (Android will ask to allow installing from this source).

## Google sign-in

Sign-in uses Android's Credential Manager, so it happens in a native sheet, not in a WebView
(Google blocks Google sign-in inside plain WebViews). It needs two OAuth clients in
Google Cloud Console, once:

1. **Android client**
   - Package name: `com.sufyan.fern`
   - SHA-1: `A1:80:7B:E3:18:D3:31:DA:E2:C7:81:AB:A6:DF:41:31:E1:D7:79:58`
   - (the app also shows its own package and SHA-1 in the sign-in setup dialog, in case the key ever changes)
2. **Web application client** - copy its client ID (`....apps.googleusercontent.com`).

Then either paste that client ID into the app (Settings → Sign in with Google → it opens the setup dialog),
or bake it into the build:

```
gradle assembleRelease -PfernGoogleWebClientId=XXXX.apps.googleusercontent.com
```

Nothing else is needed; no rebuild after pasting the ID.

## Two modes

- **Phone mode** (default): the interface in `assets/mobile`, made for a phone screen, works offline, stores everything on the device.
- **Web mode** (Settings → *Open the full Fern web app*): the hosted Fern app at fern.atabits.com.
  That app is a canvas UI with a fixed desktop layout (icon rail + 230px sidebar + list + detail), so it cannot
  reflow for a phone. Web mode hands it a wider layout viewport and scales it down, which keeps every feature
  reachable, but the phone mode is the one built for a small screen.

## Data

- Phone mode stores its data on the device.
- **Import a Fern backup**: Settings → *Import a Fern backup* reads the `fern-backup-YYYY-MM-DD.db` file that
  Fern's *Generate Backup* produces (it is a SQLite database) and fills the phone UI with those tasks, lists, habits
  and countdowns.
- **Export**: Settings → *Export this phone's data* writes a JSON file to Downloads.

## Signing key

`fern-release.jks` and `keystore.properties` are committed so every CI build has the same certificate, which keeps
the Google sign-in SHA-1 stable. It is a development key: replace it with your own (and keep that one private)
before publishing on Google Play.

## Licence

Fern itself is AGPL-3.0. This wrapper app is provided under the same licence.
