# Notified

100% offline Android notification vault and optional on-device AI triage utility. `android.permission.INTERNET` is explicitly removed at compile time via manifest merger (`tools:node="remove"`).

- **Website**: https://notified.space
- **Privacy Policy**: https://notified.space/privacy/
- **Latest APK (v4.4.0)**: [GitHub Releases](https://github.com/1nc0gn30/notified/releases/latest)
- **SHA-256 (`Notified-4.4.0.apk`)**: `9c94f412bd4d0e0203e561720c4688819bc22f6bd2dec88786b21f519a843220`

## Features
- **Zero network permission** (`INTERNET`, `QUERY_ALL_PACKAGES`, `USE_EXACT_ALARM` stripped)
- **10-Second Catch-Up Briefing** with active spaced/plain OTP extraction, VIP direct reply, and noise sweep
- **Smart Action Queue** with missed calls, street addresses, and delivery `$/mi` grading
- **4-Mode Visual Maps**: App-Tag Network, Attention Flow, 24h Pulse & Heatmap, People Constellation
- **Conditional Smart Rules** + optional **Floating Triage HUD** (off by default)
- **On-Device AI (LiteRT-LM)**: import local `.litertlm` / `.task` models (Gemma / Qwen) with zero cloud calls
- **Local Backups**: JSON, AES-256-GCM encrypted backup, CSV, and Obsidian Markdown

## Verify Permissions Locally
```bash
aapt2 dump permissions Notified-4.4.0.apk
sha256sum Notified-4.4.0.apk
```

## Build From Source
Supply your own Android signing keystore in `signing/` (not committed to Git) and run:
```bash
./gradlew :app:assembleSideloadRelease
# or Play bundle with optional custom package ID:
./gradlew :app:bundlePlayRelease -PplayAppId=space.notified.app
```



## License
Licensed under the [MIT License](LICENSE).

---
Engineered by Neal Frazier Tech (@1nc0gn30) • [NullAI Platform](https://nullai.tech)
