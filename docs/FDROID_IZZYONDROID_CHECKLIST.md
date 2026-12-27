# IzzyOnDroid & F-Droid Readiness Checklist — Notified (`v4.4.0`)

Verified against commit `7f200b7` and GitHub release `v4.4.0` (`Notified-4.4.0.apk`, `58,102,621` bytes, `versionCode 13`, `applicationId: app.held`).

## Status Summary

| Gate | Status | Notes |
| --- | --- | --- |
| Public source repository | PASS | `https://github.com/1nc0gn30/notified` |
| Root `LICENSE` file | PASS | MIT License (`LICENSE` added at repo root; `Copyright (c) 2026 Neal Frazier (Neal Frazier Tech)`) |
| GitHub Release APK (`v4.4.0`) | PASS | `Notified-4.4.0.apk` attached; SHA-256 `9c94f412bd4d0e0203e561720c4688819bc22f6bd2dec88786b21f519a843220` |
| Zero proprietary SDKs / trackers | PASS | No Firebase, GMS, Play Billing, Crashlytics, AdMob, or analytics; `com.google.ai.edge.litertlm:litertlm-android:0.20.1` is Apache-2.0 |
| Network permission removed | PASS | `android.permission.INTERNET` stripped via `tools:node="remove"` in `app/src/main/AndroidManifest.xml` |
| `allowBackup="false"` | PASS | Set in `app/src/main/AndroidManifest.xml` |
| Fastlane store metadata & images | PASS | Added under `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/13.txt`, `images/icon.png` 512×512, 6 `images/phoneScreenshots/*.png` 1233×2742) |
| `BUILD.md` accuracy | PASS | Updated from `Held 2.1.0` to `Notified v4.4.0` (`versionCode 13`, `:app:assembleSideloadRelease`, `:app:bundlePlayRelease`) |
| Release signing key (`sideload`) | NOTE | `sideload` flavor intentionally keeps the v1 signing certificate (`signing/held-v1-debug.keystore`) to preserve in-place upgrades over v1–v4.4.0. F-Droid re-signs from source; for store distribution with a fresh key, use the `play` flavor (`-PplayAppId=space.notified.app`). |
| Toolchain vs. F-Droid buildserver | **VERIFY** | Uses Gradle `9.6.0`, AGP `9.5.3`, Kotlin `2.5.0`, KSP `2.3.15`, `compileSdk = 37` (`compileSdkMinor = 2`), `targetSdk = 37`, `minSdk = 29`, `composeBom = 2026.12.00`. Confirm F-Droid buildserver supports SDK 37 / AGP 9.5.3 before submitting an `fdroiddata` MR. |

## Ready Before Submitting

1. **Tag next release (optional)** so `LICENSE`, `BUILD.md`, and `fastlane/` appear on the tagged commit as well as `main`.
2. **Verify no bundled non-free model assets** exist (confirmed: models are user-imported `.litertlm`/`.task` files; nothing bundled in repo or APK).
3. **Confirm `aapt2 dump permissions Notified-4.4.0.apk`** on the attached release APK before filing so reviewers can reproduce the zero-`INTERNET` check.
4. **Pick submission target**: IzzyOnDroid can ingest the GitHub Release APK directly; F-Droid (`fdroiddata`) builds from source (verify SDK 37 / AGP 9.5.3 availability first).

## Fastlane Metadata Included

- `fastlane/metadata/android/en-US/title.txt` (9 bytes)
- `fastlane/metadata/android/en-US/short_description.txt` (67 bytes)
- `fastlane/metadata/android/en-US/full_description.txt` (2,143 bytes)
- `fastlane/metadata/android/en-US/changelogs/13.txt` (341 bytes)
- `fastlane/metadata/android/en-US/images/icon.png` (512×512 PNG)
- `fastlane/metadata/android/en-US/images/phoneScreenshots/` (6 PII-free sample screenshots, 1233×2742 PNG)

## Draft IzzyOnDroid Intake Note

- **Repo**: `https://github.com/1nc0gn30/notified`
- **Package ID**: `app.held`
- **Latest Tag**: `v4.4.0` (`versionCode 13`)
- **APK Asset**: `Notified-4.4.0.apk` (SHA-256: `9c94f412bd4d0e0203e561720c4688819bc22f6bd2dec88786b21f519a843220`)
- **License**: `MIT`
- **Categories**: `System`, `Time` / `Utility`
- **Website**: `https://notified.space`
- **Privacy Policy**: `https://notified.space/privacy/`
- **Trackers / Network**: Zero trackers; `android.permission.INTERNET` removed via `tools:node="remove"`

## Draft F-Droid `fdroiddata` YAML (`metadata/app.held.yml`)

```yaml
Categories:
  - System
License: MIT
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
