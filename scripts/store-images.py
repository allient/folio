#!/usr/bin/env python3
"""The pictures of Folio's Google Play listing, drawn by Chrome around screenshots of the sample library.

    python3 scripts/store-images.py <folder with the phone screenshots>

The tablet pictures use the screenshots of the website (apps/docs/src/assets/screenshots); the folder has the phone ones
with the same names (library.png, editor.png, …), 1080 x 2160. Each picture is a book of Folio's library: a cloth
cover with its spine. Writes into apps/mobile/fastlane/metadata/android/en-US/images.
"""
import concurrent.futures, pathlib, subprocess, sys, tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
SHOTS = ROOT / "apps/docs/src/assets/screenshots"
OUT = ROOT / "apps/mobile/fastlane/metadata/android/en-US/images"
FONT = (ROOT / "apps/docs/public/fonts/GeistVF.ttf").as_uri()
SYMBOL = (ROOT / "packages/brand/svg/folio-symbol-white.svg").as_uri()
# Two cloths take turns, each with its spine in the other one: Folio's green and a skin tone.
GREEN, SKIN, INK = "#2F7A68", "#F0DAC8", "#1E2B28"
PICTURES = [("library", "Notes, canvases and books together"), ("editor", "Write by hand, like on paper"), ("reader", "Read with a pen in hand"),
    ("canvas", "A canvas with no edges"), ("brushes", "Twelve pens, any color you like"), ("study", "Turn your notes into study cards"),
    ("foliodrop", "Your notes in any browser on your Wi-Fi"), ("library-dark", "Easy on the eyes at night")]
BASE = """<meta charset=utf-8><style>@font-face{font-family:Geist;src:url(%s);font-weight:100 900}*{box-sizing:border-box;margin:0}
body{font-family:Geist;color:#fff;overflow:hidden;position:relative;width:100vw;height:100vh}
.spine{position:absolute;inset:0 auto 0 0;box-shadow:inset -.25vw 0 0 rgba(0,0,0,.12)}
.device{position:absolute;background:#111816;overflow:hidden;box-shadow:0 1.4vw 4vw rgba(30,43,40,.3)}.device img{display:block;width:100%%}
</style>""" % FONT

def draw(target, width, height, body):
    with tempfile.TemporaryDirectory() as place:
        page = pathlib.Path(place, "p.html"); page.write_text(BASE + body); target.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run([CHROME, "--headless", "--allow-file-access-from-files", "--hide-scrollbars", "--force-device-scale-factor=1", f"--user-data-dir={place}/c",
            f"--window-size={width},{height}", f"--screenshot={target}", page.as_uri()], check=True, capture_output=True, timeout=60)
    # Play takes no transparency.
    subprocess.run(["uv", "run", "-q", "--with", "pillow", "python", "-c", "import sys;from PIL import Image as I;p=sys.argv[1];i=I.open(p).convert('RGB');assert i.size==(int(sys.argv[2]),int(sys.argv[3])),i.size;i.save(p,optimize=True)", str(target), str(width), str(height)], check=True)

def device(shot, x, y, width, bezel, radius):
    return f"<div class=device style='left:{x}px;top:{y}px;width:{width + 2 * bezel}px;padding:{bezel}px;border-radius:{radius}px'><img style='border-radius:{radius - bezel}px' src='{shot.as_uri()}'></div>"

def picture(target, phone, shot, words, green, beside):
    width, height = (1080, 1920) if phone else (1440, 2560)
    spine, size, bezel = (56, 78, 14) if phone else (76, 112, 20)
    wide = shot.name == "foliodrop.png"
    screen = width - spine - (110 if wide else 334 if phone else 200)
    x = spine + (width - spine - screen - 2 * bezel) // 2; top = 366 if phone else 510
    body = f"<body style='background:{GREEN if green else SKIN};color:{'#fff' if green else INK}'><div class=spine style='width:{spine}px;background:{SKIN if green else GREEN}'></div>"
    body += f"<h1 style='position:absolute;left:{spine + (width - spine) * .07:.0f}px;right:{width * .06:.0f}px;top:{height * .048:.0f}px;font-size:{size}px;line-height:1.08;font-weight:650;letter-spacing:-.03em;text-wrap:balance'>{words}</h1>"
    body += device(shot, x, top, screen, bezel, 34 if wide else 56 if phone else 52)
    if wide:  # The note on the computer, and under it the device it comes from.
        size = 480 if phone else 720
        body += device(beside, width - size - (90 if phone else 110), top + (380 if phone else 590), size, bezel, 40)
    draw(target, width, height, body)

def main(phones):
    for folder in ("phoneScreenshots", "sevenInchScreenshots", "tenInchScreenshots"):
        (OUT / folder).mkdir(parents=True, exist_ok=True)
        for old in (OUT / folder).glob("*.png"): old.unlink()
    def one(item):
        i, (name, words) = item
        tablet = SHOTS / f"{name}.png"; phone = tablet if name == "foliodrop" else phones / f"{name}.png"
        picture(OUT / f"phoneScreenshots/{i}_{name}.png", True, phone, words, i % 2 == 1, phones / "editor.png")
        ten = OUT / f"tenInchScreenshots/{i}_{name}.png"; picture(ten, False, tablet, words, i % 2 == 1, SHOTS / "editor.png")
        (OUT / f"sevenInchScreenshots/{i}_{name}.png").write_bytes(ten.read_bytes())
    with concurrent.futures.ThreadPoolExecutor(3) as pool: list(pool.map(one, enumerate(PICTURES, 1)))
    draw(OUT / "featureGraphic.png", 1024, 500, f"""<body style='background:{GREEN}'><div class=spine style='width:36px;background:{SKIN}'></div>
        <img src='{SYMBOL}' style='position:absolute;left:62px;top:84px;height:110px'><h1 style='position:absolute;left:84px;top:204px;font-size:84px;line-height:1;font-weight:680;letter-spacing:-.04em'>Folio</h1>
        <p style='position:absolute;left:86px;top:308px;width:390px;font-size:30px;line-height:1.25;font-weight:450'>Handwritten notes and a reader for your books</p>"""
        + device(SHOTS / "library.png", 508, 116, 280, 8, 20) + device(SHOTS / "editor.png", 694, 44, 300, 8, 20))

if __name__ == "__main__": main(pathlib.Path(sys.argv[1]).resolve())
