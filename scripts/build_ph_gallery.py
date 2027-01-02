#!/usr/bin/env python3
"""
Generate 5 razor-sharp 1270x760 Product Hunt Gallery Slides + 240x240 Thumbnail
for Notified v4.4.0 (notified.space) using real Android device screenshots.
"""
from __future__ import annotations

import base64
import html
import subprocess
from pathlib import Path
from PIL import Image

ROOT = Path("/home/zoth/NullAITech/notified")
SHOTS = ROOT / "website" / "public" / "screenshots"
LOGO = ROOT / "website" / "public" / "assets" / "notified-logo.png"
OUT = ROOT / "docs" / "product-hunt-assets"
TMP = Path("/tmp/notified-ph-build")


def data_uri(p: Path) -> str:
    mime = "image/png" if p.suffix.lower() == ".png" else "image/jpeg"
    return f"data:{mime};base64,{base64.b64encode(p.read_bytes()).decode('ascii')}"


def render_slide(html_str: str, out_png: Path) -> None:
    TMP.mkdir(parents=True, exist_ok=True)
    hfile = TMP / f"{out_png.stem}.html"
    hfile.write_text(html_str, encoding="utf-8")
    subprocess.run(
        [
            "google-chrome",
            "--headless=new",
            "--disable-gpu",
            "--no-sandbox",
            "--hide-scrollbars",
            "--window-size=1270,760",
            "--force-device-scale-factor=1",
            f"--screenshot={out_png}",
            f"file://{hfile}",
        ],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


SLIDE_CSS = """
*{box-sizing:border-box;margin:0;padding:0}
body{
  width:1270px;height:760px;overflow:hidden;
  background:#0D0F0D;color:#F3EFE6;
  font-family:-apple-system,BlinkMacSystemFont,'Inter','Segoe UI',sans-serif;
  position:relative;
  background-image:radial-gradient(ellipse 70% 60% at 78% 50%, rgba(226,179,90,0.11), transparent 72%);
}
.frame{
  position:absolute;inset:24px;
  border:1px solid rgba(255,255,255,0.09);
  display:grid;
  grid-template-columns:1.08fr 0.92fr;
  align-items:center;
  padding:46px 56px;
  gap:40px;
}
.left{display:flex;flex-direction:column;justify-content:space-between;height:100%;}
.brand-row{display:flex;align-items:center;gap:12px;}
.brand-row img{width:38px;height:38px;border-radius:9px;}
.brand-name{font-family:Georgia,serif;font-size:21px;color:#FAF6EE;letter-spacing:-0.01em;}
.brand-tag{font-family:ui-monospace,monospace;font-size:11px;letter-spacing:0.2em;text-transform:uppercase;color:#8BC49A;margin-left:auto;padding:5px 10px;border:1px solid rgba(139,196,154,0.34);background:rgba(139,196,154,0.08);}
.copy{margin:auto 0;}
.eyebrow{font-family:ui-monospace,monospace;font-size:12px;letter-spacing:0.24em;text-transform:uppercase;color:#E2B35A;margin-bottom:14px;}
h1{font-family:Georgia,serif;font-size:54px;line-height:1.05;font-weight:400;letter-spacing:-0.025em;color:#FAF6EE;margin-bottom:18px;}
h1 em{color:#E8C170;font-style:italic;}
.sub{font-size:19px;line-height:1.52;color:#AEB4AC;max-width:540px;margin-bottom:26px;}
.points{list-style:none;border-top:1px solid rgba(255,255,255,0.09);padding-top:18px;display:flex;flex-direction:column;gap:10px;}
.points li{font-size:15.5px;color:#DDE1DA;display:flex;align-items:baseline;gap:10px;}
.points li::before{content:'—';color:#E2B35A;font-family:ui-monospace,monospace;}
.proof-box{
  margin-top:20px;padding:14px 16px;
  border:1px solid rgba(226,179,90,0.32);
  background:#141714;
  font-family:ui-monospace,monospace;font-size:13px;line-height:1.6;color:#D8DFD5;
}
.proof-box .ok{color:#8BC49A;font-weight:700;}
.foot{font-family:ui-monospace,monospace;font-size:11px;letter-spacing:0.11em;text-transform:uppercase;color:#7F877E;display:flex;gap:18px;white-space:nowrap;}
.foot strong{color:#E2B35A;}
.right{display:flex;justify-content:center;align-items:center;gap:18px;height:100%;}
.phone{
  width:276px;
  border-radius:30px;
  padding:8px;
  background:#1A1D19;
  border:1px solid rgba(226,179,90,0.34);
  box-shadow:0 28px 64px rgba(0,0,0,0.72);
}
.phone.lg{width:292px;}
.phone.sm{width:228px;opacity:0.94;transform:translateY(22px);}
.phone img{width:100%;height:auto;border-radius:22px;display:block;}
"""


def make_slide_html(
    logo_uri: str,
    badge: str,
    eyebrow: str,
    headline_html: str,
    sub: str,
    points: list[str],
    phones_html: str,
    proof_html: str = "",
) -> str:
    pts = "".join(f"<li>{html.escape(p)}</li>" for p in points)
    return f"""<!DOCTYPE html>
<html><head><meta charset="utf-8"><style>{SLIDE_CSS}</style></head><body>
<div class="frame">
  <div class="left">
    <div class="brand-row">
      <img src="{logo_uri}" alt="Notified logo" />
      <span class="brand-name">Notified v4.4</span>
      <span class="brand-tag">{html.escape(badge)}</span>
    </div>
    <div class="copy">
      <div class="eyebrow">{html.escape(eyebrow)}</div>
      <h1>{headline_html}</h1>
      <p class="sub">{html.escape(sub)}</p>
      <ul class="points">{pts}</ul>
      {proof_html}
    </div>
    <div class="foot">
      <span><strong>notified.space</strong></span>
      <span>Android 10–17</span>
      <span>MIT Open Source</span>
      <span>0 Network Permission</span>
    </div>
  </div>
  <div class="right">{phones_html}</div>
</div>
</body></html>"""


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    logo_uri = data_uri(LOGO)

    # Thumbnail 512x512 (Product Hunt accepts >=240x240 PNG)
    with Image.open(LOGO) as im:
        im.resize((512, 512), Image.Resampling.LANCZOS).save(OUT / "00-thumbnail-512x512.png")

    s_timeline = data_uri(SHOTS / "timeline-dark.png")
    s_briefing = data_uri(SHOTS / "briefing-dark.png")
    s_queue = data_uri(SHOTS / "queue-dark.png")
    s_ai = data_uri(SHOTS / "ai-dark.png")
    s_map = data_uri(SHOTS / "map-dark.png")

    slides = [
        (
            "01-hero-offline-vault.png",
            make_slide_html(
                logo_uri,
                "ZERO INTERNET PERMISSION",
                "Offline Android Notification Vault",
                "Swipe Away Noise.<br><em>Never Lose an Alert.</em>",
                "Notified archives every Android notification in local SQLite — with android.permission.INTERNET stripped at compile time.",
                [
                    "1-tap OTP code extraction (Chase, 2FA, login codes)",
                    "Instant search across 7d / 30d / all-time history",
                    "100% free, zero ads, zero accounts, MIT open source",
                ],
                f'<div class="phone lg"><img src="{s_timeline}" alt="Notified Timeline" /></div>',
            ),
        ),
        (
            "02-catchup-briefing-and-queue.png",
            make_slide_html(
                logo_uri,
                "10-SECOND CATCH-UP",
                "Smart Triage & Action Queue",
                "Turn Alert Chaos Into<br><em>Clear Next Steps.</em>",
                "Wake up to a 10-second Catch-Up Briefing and an Action Queue that surfaces missed calls, client leads, and delivery $/mi offers.",
                [
                    "VIP direct reply & active OTP pinning right at the top",
                    "Auto-extracts missed calls, street addresses & gig offers",
                    "Conditional Smart Rules + dry-run simulator sweep noise automatically",
                ],
                f'<div class="phone sm"><img src="{s_briefing}" alt="Catch-Up Briefing" /></div><div class="phone sm" style="transform:translateY(-18px);"><img src="{s_queue}" alt="Action Queue" /></div>',
            ),
        ),
        (
            "03-on-device-ai-gemma.png",
            make_slide_html(
                logo_uri,
                "LOCAL LITERT-LM AI",
                "Optional On-Device Task Agent",
                "Ask AI to Triage.<br><em>Zero Cloud Calls.</em>",
                "Import local Gemma or Qwen weights (.litertlm / .task) directly on your phone to summarize threads, build rules, or promote VIPs.",
                [
                    "Plain-English commands with 1-tap Undo on every tool call",
                    "Runs completely offline inside your device runtime",
                    "Zero API keys, zero subscription fees, zero telemetry",
                ],
                f'<div class="phone lg"><img src="{s_ai}" alt="Notified Local AI" /></div>',
            ),
        ),
        (
            "04-visual-attention-maps.png",
            make_slide_html(
                logo_uri,
                "4-MODE VISUAL MAPS",
                "See What Steals Your Focus",
                "Audit Your Attention<br><em>In One Glance.</em>",
                "Spot which apps and senders dominate your day across four interactive visualizations: App-Tag Network, Attention Flow, 24h Heatmap, and People Constellation.",
                [
                    "Identify noisy notification channels in seconds",
                    "Shift Focus mode silences non-VIP alerts during work",
                    "Export encrypted AES-256-GCM, JSON, CSV, or Obsidian Markdown",
                ],
                f'<div class="phone lg"><img src="{s_map}" alt="Notified Visual Map" /></div>',
            ),
        ),
        (
            "05-verifiable-privacy-proof.png",
            make_slide_html(
                logo_uri,
                "VERIFY IT YOURSELF",
                "Cryptographically Verifiable Privacy",
                "Don’t Trust Promises.<br><em>Inspect the APK.</em>",
                "Most notification loggers ask for full notification access AND internet access. Notified removes INTERNET via Gradle manifest merger so it physically cannot phone home.",
                [
                    "Android Auto Backup disabled so notifications never sync to cloud",
                    "Open MIT source code + published SHA-256 release checksums",
                    "Looking for Android 10–17 beta testers today — join in 30 seconds",
                ],
                f'<div class="phone lg"><img src="{s_timeline}" alt="Notified Verified APK" /></div>',
                proof_html="""<div class="proof-box">$ aapt2 dump permissions Notified-4.4.0.apk<br><span class="ok">✓ android.permission.INTERNET — NOT PRESENT (stripped)</span><br><span class="ok">✓ QUERY_ALL_PACKAGES — NOT PRESENT</span></div>""",
            ),
        ),
    ]

    for fname, hstr in slides:
        out_png = OUT / fname
        render_slide(hstr, out_png)
        print(f"BUILT {out_png.name} ({out_png.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    main()
