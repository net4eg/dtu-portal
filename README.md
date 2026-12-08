# DTU Portal

An Android app that opens the two student services Ziad uses in one place:

- **The Platform** (Nobil Platform, Delta Technological University): https://dtu.deltateach.com/
- **Ibn al-Haytham** (student affairs system): https://193.227.50.84/?num=3543

Built for personal use. Not published to any app store.

## What it does

- Each site in its own hardened WebView, with cookies so a login survives between sessions.
- Home screen with quick links, English/Arabic switch (English by default), System/Light/Dark appearance, text size and Mobile/Desktop mode remembered per site.
- A Settings screen for language, appearance, app lock and updates.
- Optional app lock using the phone's fingerprint or face, with the device PIN as fallback. Off by default.
- Certificate errors always stop the connection. The only exception is the bare-IP Ibn al-Haytham host, and only after a dialog that names the reason, with a warning bar on screen for as long as that exception is in use. The main portal always fails closed.
- No analytics, no ads, no third-party SDKs. Permissions: INTERNET, USE_BIOMETRIC, USE_FINGERPRINT (API 27 and below), REQUEST_INSTALL_PACKAGES (for the update flow).

## Updates

Once a day, on the first open of the day, the app asks GitHub for this repository's latest release, compares its tag with the installed version, and offers the APK attached to that release. The download is handed to the Android installer; nothing installs itself. If there is no network, or the check fails, the app opens and works exactly as before. Settings shows the current version, a manual check button and the result.

## Building

You need JDK 17 and the Android SDK (compileSdk 34, build-tools 34.0.0).

```
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease
```

The signing key is **not** in this repository. To sign a release, add `keystore/keystore.properties` with `storePassword`, `keyAlias` and `keyPassword`, and put the keystore at `keystore/dtu-portal-release.jks`. Without it the build produces an unsigned APK.

## Releases

Each release tag is the version, for example `1.1`, and carries one asset: `dtu-portal-1.1.apk`, signed with the same key as every previous release. The app only installs a build with the same signature as the one already on the phone.
