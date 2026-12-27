# IzzyOnDroid & F-Droid Readiness Checklist — Notified (`v4.4.0`)

Verified against commit `7f200b7` and GitHub release `v4.4.0` (`Notified-4.4.0.apk`, `58,102,621` bytes, `versionCode 13`, `applicationId: app.held`).

## Status Summary

| Gate | Status | Notes |
| --- | --- | --- |
| Public source repository | PASS | `https://github.com/1nc0gn30/notified` |
| GitHub Release APK (`v4.4.0`) | PASS | `Notified-4.4.0.apk` attached; SHA-256 `9c94f412bd4d0e0203e561720c4688819bc22f6bd2dec88786b21f519a843220` |
| Zero proprietary SDKs / trackers | PASS | No Firebase, GMS, Play Billing, Crashlytics, AdMob, or analytics; `com.google.ai.edge.litertlm:litertlm-android:0.20.1` is Apache-2.0 |
| Network permission removed | PASS | `android.permission.INTERNET` stripped via `tools:node="remove"` in `app/src/main/AndroidManifest.xml` |
| `allowBackup="false"` | PASS | Set in `app/src/main/AndroidManifest.xml` |
| Fastlane store metadata | PASS | Added under `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/13.txt`) |
| Root `LICENSE` file | **BLOCKER** | GitHub reports `license: null`. Both IzzyOnDroid and F-Droid require an explicit FOSS license file before listing. |
| Release signing key (`sideload`) | **REVIEW** | `app/build.gradle.kts` `sideload` flavor uses `signing/held-v1-debug.keystore` (Android debug cert). Fine for F-Droid (re-signs from source); IzzyOnDroid prefers a dedicated non-debug release key for production apps, though rotating keys breaks in-place upgrades over v1–v4.4.0. |
| `BUILD.md` accuracy | **STALE** | Still describes `Held 2.1.0` (`versionCode 3`, commit `06aee127`, `:app:assembleRelease`) rather than `Notified v4.4.0` (`versionCode 13`, `:app:assembleSideloadRelease`). |
| `README.md` / `privacy` domain string | **MINOR** | References `nullai.sns` in footer; consider keeping canonical `https://nullai.tech` alongside or in place of it. |
| Toolchain vs. F-Droid buildserver | **VERIFY** | Uses Gradle `9.6.0`, AGP `9.5.3`, Kotlin `2.5.0`, KSP `2.3.15`, `compileSdk = 37` (`compileSdkMinor = 2`), `targetSdk = 37`, `minSdk = 29`, `composeBom = 2026.12.00`. Confirm F-Droid buildserver supports SDK 37 / AGP 9.5.3 before submitting an `fdroiddata` MR. |

## Required Action Before Submitting

1. **Choose and commit a FOSS `LICENSE` file** in repo root (e.g., `MIT`, `Apache-2.0`, or `GPL-3.0-only`). Until this exists, `website/public/index.html` FAQ ("Is Notified free and open source?") is also legally ambiguous to directory reviewers.
2. **Verify no bundled non-free model assets** exist (confirmed: models are user-imported `.litertlm`/`.task` files; nothing bundled in repo or APK).
3. **Decide signing path for IzzyOnDroid**:
   - Keep `sideload` key to preserve in-place upgrades for existing sideload users, **or**
   - Issue a dedicated release key under a fresh `applicationId` (e.g. `space.notified.app`, matching the `play` flavor override `-PplayAppId=space.notified.app`) if targeting clean store distribution.
4. **Update `BUILD.md`** to reflect `v4.4.0` / `versionCode 13` / `:app:assembleSideloadRelease` and JDK/SDK requirements.
5. **Confirm `aapt2 dump permissions Notified-4.4.0.apk`** on the attached release APK before submitting so reviewers can reproduce the zero-`INTERNET` check.

## Optional Metadata Polish (IzzyOnDroid / F-Droid)

Fastlane files created in this repo:
- `fastlane/metadata/android/en-US/title.txt` (9 bytes)
- `fastlane/metadata/android/en-US/short_description.txt` (67 bytes)
- `fastlane/metadata/android/en-US/full_description.txt` (2,143 bytes)
- `fastlane/metadata/android/en-US/changelogs/13.txt` (341 bytes)

Note: phone screenshots exist at `website/public/screenshots/*.png` (sample PII-free data). Once the license and signing decisions are finalized, PNG screenshots can optionally be copied into `fastlane/metadata/android/en-US/images/phoneScreenshots/` and the app icon into `images/icon.png`.

## Draft IzzyOnDroid Intake Note

- **Repo**: `https://github.com/1nc0gn30/notified`
- **Package ID**: `app.held`
- **Latest Tag**: `v4.4.0` (`versionCode 13`)
- **APK Asset**: `Notified-4.4.0.apk` (SHA-256: `9c94f412bd4d0e0203e561720c4688819bc22f6bd2dec88786b21f519a843220`)
- **License**: `TBD — add root LICENSE before filing`
- **Categories**: `System`, `Time` / `Utility`
- **Website**: `https://notified.space`
- **Privacy Policy**: `https://notified.space/privacy/`
- **Trackers / Network**: Zero trackers; `android.permission.INTERNET` removed via `tools:node="remove"`

## Draft F-Droid `fdroiddata` YAML (`metadata/app.held.yml`)

```yaml
Categories:
  - System
License: TBD  # Replace with chosen SPDX ID (e.g., MIT, Apache-2.0, GPL-3.0-only)
AuthorName: Neal Frazier
WebSite: https://notified.space
SourceCode: https://github.com/1nc0gn30/notified
IssueTracker: https://github.com/1nc0gn30/notified/issues
Changelog: https://github.com/1nc0gn30/notified/releases

AutoName: Notified

RepoType: git
Repo: https://github.com/1nc0gn30/notified.git

Builds:
  - versionName: 4.4.0
    versionCode: 13
    commit: v4.4.0
    subdir: app
    gradle:
      - sideload
    # Remove signingConfig in prebuild or supply F-Droid build flavor override before MR

AutoUpdateMode: Version
UpdateCheckMode: Tags
UpdateCheckData: app/build.gradle.kts|versionCode\s*=\s*(\d+)|.|versionName\s*=\s*"([^"]+)"
CurrentVersion: 4.4.0
CurrentVersionCode: 13
```
