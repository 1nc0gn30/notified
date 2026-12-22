# Held 2.1.0 build

Commit: `06aee127e6346c525ab0f66003083947547fe3af`
Branch: `cursor/held-v2-3758`
applicationId: `app.held`
versionName: `2.1.0`
versionCode: `3`

This commit is the v2.1 release. The archive `held-repo.tar.gz` is the full source tree at that commit, including `.git` history, `signing/held-v1-debug.keystore`, and the Gradle wrapper.

## Release signing

The release build uses `signing/held-v1-debug.keystore`. It is the same Android debug certificate that signed v1 (`artifacts/held-debug.apk`), so 2.1.0 installs over v1.

- Keystore file: `signing/held-v1-debug.keystore`
- Keystore password: `android`
- Key alias: `androiddebugkey`
- Key password: `android`

Certificate SHA-256: `2479d7d401952cb6ade41fb354a9960285fc0c943c61b53f2a0d5c03b852badf`

## Build

Requires JDK 17 or 21 and Android SDK platform 37.2. Point `ANDROID_HOME` at the SDK. Do not rely on `local.properties`; it is machine-specific and is not in this archive.

```bash
tar -xzf held-repo.tar.gz
cd tmp-f655526ad7d4c847
export ANDROID_HOME="$HOME/android-sdk"
./gradlew :app:assembleRelease
```

The signed APK is `app/build/outputs/apk/release/app-release.apk`.

Unit tests:

```bash
./gradlew :app:testDebugUnitTest
```
