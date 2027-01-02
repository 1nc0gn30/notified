# Notified v4.4.0 — Product Hunt Launch & Android Tester Recruitment Kit

**Product URL:** `https://notified.space`  
**Direct APK Download:** `https://github.com/1nc0gn30/notified/releases/latest`  
**Source Repo (MIT):** `https://github.com/1nc0gn30/notified`  
**Beta Tester Hub:** `https://notified.space/beta/`  
**Gallery Assets (`1270×760` + `512×512` Thumbnail):** `/home/zoth/NullAITech/notified/docs/product-hunt-assets/`

---

## 1. Exact Product Hunt Submission Fields (Copy-Paste Ready)

- **Name:** `Notified`
- **Tagline (57 / 60 chars):**  
  `Offline Android notification vault with zero internet access`
- **Alternate Tagline (55 / 60 chars):**  
  `Android notification history & local AI — zero internet`
- **Link:** `https://notified.space`
- **Description (249 / 260 chars):**  
  `Notified archives every Android notification in local SQLite so you never lose OTP codes, client messages, or delivery offers. android.permission.INTERNET is stripped at compile time. Optional on-device Gemma/Qwen AI via LiteRT-LM. Free & MIT open source.`
- **Topics (choose 3):**
  1. `Android`
  2. `Privacy`
  3. `Productivity` *(or `Open Source`)*
- **Pricing:** `Free` (Open Source · MIT License)
- **Gallery Upload Order (from `docs/product-hunt-assets/`):**
  1. Thumbnail: `00-thumbnail-512x512.png`
  2. Slide 1: `01-hero-offline-vault.png`
  3. Slide 2: `02-catchup-briefing-and-queue.png`
  4. Slide 3: `03-on-device-ai-gemma.png`
  5. Slide 4: `04-visual-attention-maps.png`
  6. Slide 5: `05-verifiable-privacy-proof.png`

---

## 2. Maker First Comment (Post Immediately on Launch to Recruit Testers!)

> Hey Product Hunt! I’m Neal, the maker of **Notified** (v4.4.0).
>
> **Why I built this:**
> Android’s built-in Notification History cuts off after 24 hours, has no search, and most third-party notification logger apps request BOTH full Notification Listener access AND full Internet access — which means every bank alert, 2FA code, and private text you receive sits one SDK call away from a remote server.
>
> **How Notified is different:**
> - **Hard privacy boundary:** `android.permission.INTERNET` is explicitly stripped at compile time via Gradle manifest merger (`tools:node="remove"`), along with `QUERY_ALL_PACKAGES` and Android Auto Backup. You can verify it yourself in 2 seconds with `aapt2 dump permissions Notified-4.4.0.apk`.
> - **10-Second Catch-Up & Action Queue:** Pulls active OTP codes (1-tap copy), missed calls, street addresses, and gig/delivery offers (`$/mi` grading) out of the noise.
> - **4-Mode Visual Attention Maps:** See which apps send 40+ alerts you never open (`48% Signal`), then mute or auto-sweep them with conditional Smart Rules.
> - **Optional 100% On-Device AI (LiteRT-LM):** Import local Gemma or Qwen weights (`.litertlm` / `.task`) to summarize alerts or build rules in plain English — zero cloud calls, zero API keys.
> - **100% Free & MIT Open Source:** Zero ads, zero accounts, local AES-256-GCM / JSON / CSV / Obsidian Markdown export.
>
> **Looking for Android 10–17 beta testers today!**
> Grab the signed APK directly at https://notified.space (or GitHub Releases) and test it for 24 hours. I’d especially love feedback on:
> 1. Your OEM + Android version (Samsung One UI, Pixel, OnePlus, Motorola, GrapheneOS) — does background notification capture stay alive cleanly?
> 2. Any OTP formats or delivery/messaging apps whose alerts didn’t group cleanly?
> 3. What Smart Rule or export format you’d want next?
>
> Drop your device + feedback below or join the tester list at https://notified.space/beta/ — I’ll reply to every single comment today!

---

## 3. High-Conversion Tester Recruitment Posts (Post Same Day as PH Launch)

### A. Reddit — `r/androidapps` & `r/opensource` & `r/privacy`
- **Title:** `[DEV] I built an open-source Android notification vault + local Gemma AI triage app with android.permission.INTERNET stripped at compile time — looking for Android 10–17 testers`
- **Body:**
  > Most notification history apps ask for Notification Access + Internet Permission. I wanted something I could actually trust with bank alerts and 2FA codes, so I built **Notified** (MIT open source, free, zero ads).
  >
  > - `android.permission.INTERNET` is explicitly removed via manifest merger (`tools:node="remove"`) — verify with `aapt2 dump permissions Notified-4.4.0.apk`
  > - Local SQLite archive with 1-tap OTP copy, 10-Second Catch-Up briefing, Action Queue, Smart Auto-Sweep Rules, and 4-Mode Visual Maps (shows which apps spam you with 0 opens)
  > - Optional completely offline LiteRT-LM AI agent (bring your own local Gemma/Qwen `.litertlm` file)
  > - Encrypted AES-256-GCM, JSON, CSV, and Obsidian Markdown backups
  >
  > **APK & Source:** https://notified.space | https://github.com/1nc0gn30/notified  
  > **Beta Feedback / Google Play Closed Testing Opt-In:** https://notified.space/beta/
  >
  > Looking for honest real-world testing across Pixel, Samsung One UI, OnePlus, Xiaomi, and GrapheneOS — let me know if OEM battery killers drop the listener or if any OTP patterns miss!

### B. Reddit — `r/TestersCommunity` / `r/AndroidClosedTesting` (For Google Play 12-Tester / 14-Day Gate)
- **Title:** `Looking for 15 Android testers for Notified (100% offline, zero-internet notification vault + local AI) — happy to test your app back!`
- **Body:**
  > Built **Notified**, an MIT open-source Android notification history vault & triage app with zero internet permission (`INTERNET` stripped in manifest).
  > - Direct APK + Tester Signup: https://notified.space/beta/
  > - Takes 30 seconds to install & verify. Drop your app link in the comments and I’ll install + keep yours active for 14 days too!

### C. Hacker News — `Show HN`
- **Title:** `Show HN: Notified – Offline Android notification vault with INTERNET permission stripped`
- **URL:** `https://notified.space`
- **First Comment:** Paste the technical core of the Maker Comment highlighting `tools:node="remove"`, `aapt2 dump permissions`, LiteRT-LM local Gemma weights, and asking for OEM battery-optimization / NotificationListenerService feedback.

### D. LinkedIn & X/Twitter Launch Post
> Android’s built-in notification history deletes everything after 24 hours — and most third-party notification loggers request full Internet access alongside full Notification Access.
>
> Today I’m launching **Notified v4.4** on Product Hunt:
> - 100% offline Android notification vault (`android.permission.INTERNET` stripped at compile time)
> - 10-Second Catch-Up Briefing + 1-tap OTP copy + Action Queue
> - 4-Mode Visual Maps showing which apps steal your attention with zero opens
> - Optional on-device Gemma/Qwen AI via LiteRT-LM — zero cloud calls
> - Free, zero ads, MIT open source
>
> Looking for Android 10–17 beta testers to put it through real workdays.
> Download APK & join beta: https://notified.space/beta/
> (Link to Product Hunt launch in comments!)

---

## 4. Launch Day Execution Checklist (Best Timing: 12:01 AM PT / 3:01 AM ET)
1. Schedule Product Hunt launch for **12:01 AM PT** (Tuesday–Thursday gets highest organic hunter traffic; or launch immediately if you want testers tonight!).
2. Upload all 6 images from `docs/product-hunt-assets/` in numbered order (`00` thumbnail + `01`–`05` slides).
3. Post the Maker First Comment within 2 minutes of going live.
4. Cross-post to `r/androidapps`, `r/privacy`, `r/opensource`, `Show HN`, LinkedIn, and X linking to both `https://notified.space/beta/` and your live Product Hunt URL.
5. Watch incoming tester signups & bug reports live in your **Netlify Forms Inbox** (`http://127.0.0.1:8197`).
