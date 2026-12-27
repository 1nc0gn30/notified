# Notified v4.4.0 Build Guide

- **Tag / Version**: `v4.4.0` (`versionName = "4.4.0"`, `versionCode = 13`)
- **Application ID**: `app.held` (optional Play override via `-PplayAppId=space.notified.app`)
- **SDK Targets**: `minSdk = 29`, `compileSdk = 37` (`compileSdkMinor = 2`), `targetSdk = 37`
- **Toolchain**: JDK 17 or 21, Gradle `9.6.0` (wrapper included), AGP `9.5.3`, Kotlin `2.5.0`, KSP `2.3.15`

## Prerequisites

Point `ANDROID_HOME` to your Android SDK (with platform `37.2`). Do not commit `local.properties` or any keystore files under `signing/`.

## Build Flavors & Signing

Two product flavors are defined in `app/build.gradle.kts`:

1. **`sideload` (GitHub Release APK)**:
   - Keeps the original v1 signing certificate (`signing/held-v1-debug.keystore`) so existing sideload users upgrade in place without losing local SQLite history.
   - Pass credentials via Gradle properties: `SIDELOAD_STORE_PASS`, `SIDELOAD_KEY_PASS`.
   - Build command:
     ```bash
     ./gradlew :app:assembleSideloadRelease
     ```
2. **`play` (Google Play App Bundle `.aab`)**:
   - Uses a dedicated upload keystore at `signing/held-play-upload.jks` (`HELD_PLAY_STORE_PASS`, `HELD_PLAY_KEY_ALIAS`, `HELD_PLAY_KEY_PASS`).
   - Build command:
     ```bash
     ./gradlew :app:bundlePlayRelease -PplayAppId=space.notified.app
     ```

For clean FOSS source rebuilds (such as F-Droid), supply your own keystore or strip the `signingConfig` assignment in `app/build.gradle.kts`.

## Tests & Verification

```bash
./gradlew :app:testSideloadDebugUnitTest
aapt2 dump permissions app/build/outputs/apk/sideload/release/app-sideload-release.apk
sha256sum app/build/outputs/apk/sideload/release/app-sideload-release.apk
```

Confirm `android.permission.INTERNET`, `QUERY_ALL_PACKAGES`, and `USE_EXACT_ALARM` are absent from the compiled manifest.
