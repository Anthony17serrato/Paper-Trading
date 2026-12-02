#!/usr/bin/env python3
"""Builds the Google Play store graphics into docs/store/.

Renders HTML templates with headless Chrome, so it needs Google Chrome and nothing else
(stdlib Python only). Fonts come from Google Fonts at render time: Inter at its display optical
size, the "Inter Display" cut.

    STORE=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*StoreScreenshots*'
    python3 tools/store/make_store_graphics.py

Inputs: composeApp/build/store/raw/*.png (from StoreScreenshots.kt) and the launcher artwork in
androidApp/src/main/res/drawable/ic_launcher_foreground.xml.
Outputs: icon-512.png, feature-graphic.png, screenshot-N.png (1080x1920).
"""
import html
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "composeApp/build/store/raw"
OUT = ROOT / "docs/store"
ICON_XML = ROOT / "androidApp/src/main/res/drawable/ic_launcher_foreground.xml"
CHROME = os.environ.get(
    "CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
)

EMERALD, EMERALD_DARK, MINT, INK, VIOLET = "#006C4C", "#004D36", "#89F8C7", "#002114", "#6B4FA0"

# Raw screen → headline. 5-promoted and 6-profile are left out until the harness captures them
# cleanly (the promotion screen is caught mid-animation and the profile shows the home screen).
SCREENS = [
    ("1-home", "Trade real stocks with $10,000 of paper money"),
    ("2-league", "Climb weekly leagues, Bronze to Legend"),
    ("3-stock", "Real market prices. Zero risk."),
    ("4-live", "Watch your league trade live"),
]

FONT_CSS = (
    '<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>'
    '<link href="https://fonts.googleapis.com/css2?family=Inter:opsz,wght@14..32,400..900'
    '&display=block" rel="stylesheet">'
)
BASE_CSS = f"""
* {{ margin:0; padding:0; box-sizing:border-box; }}
html, body {{ overflow:hidden; }}
body {{ font-family:'Inter', sans-serif; font-optical-sizing:auto;
        font-variation-settings:'opsz' 32; -webkit-font-smoothing:antialiased; }}
"""

ANDROID = "{http://schemas.android.com/apk/res/android}"


def icon_svg(size: int, rounded: float = 0) -> str:
    """The launcher foreground (centre 72 of 108 units) on emerald, as inline SVG."""
    paths = []
    for p in ET.parse(ICON_XML).getroot().iter("path"):
        a = lambda k: p.get(ANDROID + k)
        fill = a("fillColor") or "none"
        if fill.startswith("#") and len(fill) == 9:  # #AARRGGBB
            fill = "none" if fill[1:3] == "00" else "#" + fill[3:]
        stroke = a("strokeColor")
        attrs = f'd="{a("pathData")}" fill="{fill}"'
        if stroke:
            attrs += (
                f' stroke="{stroke}" stroke-width="{a("strokeWidth")}"'
                f' stroke-linecap="{a("strokeLineCap") or "butt"}"'
                f' stroke-linejoin="{a("strokeLineJoin") or "miter"}"'
            )
        paths.append(f"<path {attrs}/>")
    r = rounded * 72
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" '
        f'viewBox="18 18 72 72"><rect x="18" y="18" width="72" height="72" rx="{r}" '
        f'fill="{EMERALD}"/>{"".join(paths)}</svg>'
    )


def phone(src: Path, width: int) -> str:
    """A raw screen in a dark-bezel phone frame, `width` px wide (screen aspect 1081:2341)."""
    bezel = round(width * 0.035)
    screen_w = width - 2 * bezel
    screen_h = round(screen_w * 2341 / 1081)
    radius = round(width * 0.12)
    return f"""
<div style="width:{width}px; padding:{bezel}px; border-radius:{radius}px;
  background:linear-gradient(145deg,#2a2f2d,#0b0d0c); position:relative;
  box-shadow:0 {round(width*0.05)}px {round(width*0.12)}px rgba(0,20,12,.55),
             0 0 0 2px rgba(255,255,255,.06) inset;">
  <div style="width:{screen_w}px; height:{screen_h}px; border-radius:{radius-bezel}px;
    overflow:hidden; background:#0e1211;">
    <img src="{src.as_uri()}" style="width:100%; display:block;">
  </div>
  <div style="position:absolute; top:{bezel + round(width*0.025)}px; left:50%;
    transform:translateX(-50%); width:{round(width*0.035)}px; height:{round(width*0.035)}px;
    border-radius:50%; background:#050605;"></div>
</div>"""


def page(body: str, w: int, h: int) -> str:
    return (
        f"<!doctype html><html><head><meta charset='utf-8'>{FONT_CSS}"
        f"<style>{BASE_CSS} body {{ width:{w}px; height:{h}px; }}</style></head>"
        f"<body>{body}</body></html>"
    )


def screenshot_html(raw: Path, headline: str) -> str:
    w, h = 1080, 1920
    body = f"""
<div style="width:{w}px; height:{h}px; position:relative; overflow:hidden;
  background:radial-gradient(120% 70% at 50% 0%, #0a8a60 0%, {EMERALD} 38%, {EMERALD_DARK} 75%, {INK} 100%);">
  <div style="position:absolute; inset:0; background:
    radial-gradient(60% 40% at 85% 90%, rgba(107,79,160,.35), transparent 70%);"></div>
  <h1 style="position:absolute; top:110px; left:80px; right:80px; text-align:center;
    color:#fff; font-weight:800; font-size:78px; line-height:1.08; letter-spacing:-1.5px; text-wrap:balance;">
    {html.escape(headline)}</h1>
  <div style="position:absolute; top:380px; left:50%; transform:translateX(-50%);">
    {phone(raw, 780)}
  </div>
</div>"""
    return page(body, w, h)


def feature_html(raw: Path) -> str:
    w, h = 1024, 500
    body = f"""
<div style="width:{w}px; height:{h}px; position:relative; overflow:hidden;
  background:linear-gradient(115deg, {INK} 0%, {EMERALD_DARK} 45%, {EMERALD} 100%);">
  <div style="position:absolute; inset:0; background:
    radial-gradient(50% 70% at 78% 30%, rgba(137,248,199,.22), transparent 70%),
    radial-gradient(40% 60% at 10% 100%, rgba(107,79,160,.35), transparent 70%);"></div>
  <div style="position:absolute; left:64px; top:0; bottom:0; display:flex;
    flex-direction:column; justify-content:center; width:560px;">
    <div style="display:flex; align-items:center; gap:24px;">
      <div style="border-radius:28px; overflow:hidden; width:112px; height:112px;
        box-shadow:0 12px 30px rgba(0,0,0,.35);">{icon_svg(112)}</div>
      <div style="color:#fff; font-weight:900; font-size:72px; letter-spacing:-2px;
        line-height:1;">Paper League</div>
    </div>
    <div style="margin-top:32px; color:{MINT}; font-weight:700; font-size:36px;
      line-height:1.2; letter-spacing:-.5px;">Trade real stocks.<br>Climb the leagues.</div>
  </div>
  <div style="position:absolute; right:56px; top:48px; transform:rotate(-6deg);">
    {phone(raw, 270)}
  </div>
</div>"""
    return page(body, w, h)


def icon_html() -> str:
    return page(icon_svg(512), 512, 512)


def render(html_text: str, out: Path, w: int, h: int, tmp: Path) -> None:
    src = tmp / (out.stem + ".html")
    src.write_text(html_text, encoding="utf-8")
    subprocess.run(
        [CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
         "--allow-file-access-from-files", "--force-device-scale-factor=1",
         "--virtual-time-budget=8000", f"--window-size={w},{h}",
         f"--screenshot={out}", src.as_uri()],
        check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    print(f"wrote {out.relative_to(ROOT)}")


def main() -> int:
    missing = [n for n, _ in SCREENS if not (RAW / f"{n}.png").exists()]
    if missing:
        print(f"missing raw screens {missing}; run the StoreScreenshots test first", file=sys.stderr)
        return 1
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as t:
        tmp = Path(t)
        render(icon_html(), OUT / "icon-512.png", 512, 512, tmp)
        render(feature_html(RAW / "2-league.png"), OUT / "feature-graphic.png", 1024, 500, tmp)
        for i, (name, headline) in enumerate(SCREENS, 1):
            render(screenshot_html(RAW / f"{name}.png", headline),
                   OUT / f"screenshot-{i}.png", 1080, 1920, tmp)
    return 0


if __name__ == "__main__":
    sys.exit(main())
