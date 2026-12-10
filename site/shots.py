# -*- coding: utf-8 -*-
"""The pictures of kubo.gemmi-e.com, made from the app's own previews.

    KUBO_PREVIEW_LANG=en ./gradlew previewNetwork previewUsers ...   (then copy app/build/previews to EN)
    KUBO_PREVIEW_LANG=fr ./gradlew previewNetwork previewUsers ...   (then copy app/build/previews to FR)
    python site/shots.py EN FR

Every picture the site uses is written to annexes/assets/shots as WebP: lossless at full size, so the small
type of the app stays sharp, and a lighter thumbnail in t/. The French copy goes to fr/ when it differs.
The social cards and the Gemmie logo are drawn here too. Needs Pillow.
"""
import io
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
import content as C  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "annexes" / "assets"
SHOTS = ASSETS / "shots"
FULL_MAX = 1600
THUMB_W = 640

BG = (8, 8, 13)
INK = (240, 240, 245)
DIM = (184, 186, 203)
GREY = (138, 140, 160)
LINE = (38, 38, 51)
RED = (255, 45, 85)
GREEN = (53, 224, 161)


def names():
    """Every picture the pages ask for."""
    wanted = {"network", "scope-full"}
    for scope in C.SCOPES:
        wanted.update(shot[0] for shot in scope["shots"])
    wanted.update(C.PICTURES.values())
    return sorted(wanted)


def save(image, path, lossless, quality=80):
    path.parent.mkdir(parents=True, exist_ok=True)
    if lossless:
        image.save(path, "WEBP", lossless=True, method=6)
    else:
        image.save(path, "WEBP", quality=quality, method=6)


def fit(image, width):
    if image.width <= width:
        return image
    return image.resize((width, round(image.height * width / image.width)), Image.LANCZOS)


def write(name, source, folder):
    image = Image.open(source).convert("RGB")
    save(fit(image, FULL_MAX), folder / f"{name}.webp", lossless=True)
    save(fit(image, THUMB_W), folder / "t" / f"{name}.webp", lossless=False, quality=82)


def font(size, bold=False):
    for name in (("consolab.ttf" if bold else "consola.ttf"), ("CascadiaMono.ttf"), ("DejaVuSansMono-Bold.ttf" if bold else "DejaVuSansMono.ttf")):
        for folder in ("C:/Windows/Fonts", "/usr/share/fonts/truetype/dejavu", "/Library/Fonts"):
            path = Path(folder) / name
            if path.exists():
                return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def social(lang, shot, out):
    """The card a link shows when it is shared: the words on the left, the port map on the right."""
    i = 0 if lang == "en" else 1
    W, H = 1200, 630
    card = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(card)
    # the picture, cut by the right edge, in a window like the app's
    pic = fit(Image.open(shot).convert("RGB"), 720)
    x0, y0 = 560, 120
    d.rectangle([x0 - 1, y0 - 31, x0 + pic.width, y0 + pic.height], outline=LINE, width=1)
    d.rectangle([x0, y0 - 30, x0 + 52, y0 - 1], fill=RED)
    d.text((x0 + 9, y0 - 25), "kubo", font=font(16, True), fill=BG)
    d.text((x0 + 66, y0 - 24), C.T["hero_bar"][i], font=font(14), fill=GREY)
    card.paste(pic, (x0, y0))
    # the wordmark
    d.rectangle([60, 64, 184, 112], fill=RED)
    d.text((74, 70), "kubo_", font=font(34, True), fill=BG)
    # the line
    words = C.T["hero_h1"][i].replace(", ", ",\n")
    d.multiline_text((60, 170), words, font=font(52, True), fill=INK, spacing=10)
    sub = "ssh · ports · docker · nginx\nfiles · scripts · cron · sudo" if lang == "en" else \
          "ssh · ports · docker · nginx\nfichiers · scripts · cron · sudo"
    d.multiline_text((60, 330), sub, font=font(22), fill=DIM, spacing=10)
    ok = C.T["hero_checks"][i][0][1]
    cw = d.textlength("M", font=font(20))
    d.text((60, 430), "[", font=font(20), fill=GREY)
    d.text((60 + cw, 430), "  OK  ", font=font(20, True), fill=GREEN)
    d.text((60 + 7 * cw, 430), "]  " + ok, font=font(20), fill=DIM)
    # Gemmie
    gx, gy = 60, 520
    d.rectangle([gx, gy, gx + 46, gy + 46], fill=BG, outline=(216, 216, 226), width=2)
    d.text((gx + 9, gy + 9), "G", font=font(24, True), fill=INK)
    d.text((gx + 23, gy + 9), "/", font=font(24, True), fill=RED)
    by = "by " if lang == "en" else "par "
    d.text((gx + 62, gy + 12), by, font=font(20), fill=GREY)
    bw = d.textlength(by, font=font(20))
    d.text((gx + 62 + bw, gy + 10), "GEMMIE", font=font(22, True), fill=INK)
    gw = d.textlength("GEMMIE", font=font(22, True))
    d.text((gx + 62 + bw + gw, gy + 10), "/", font=font(22, True), fill=RED)
    d.text((W - 60 - d.textlength("kubo.gemmi-e.com", font=font(18)), 584), "kubo.gemmi-e.com", font=font(18), fill=GREY)
    out.parent.mkdir(parents=True, exist_ok=True)
    card.save(out, "PNG", optimize=True)


def gemmie_logo(out, size=512):
    """G/ on the dark square, as the studio signs: for the search engines' knowledge of the studio."""
    image = Image.new("RGB", (size, size), BG)
    d = ImageDraw.Draw(image)
    edge = size // 32
    d.rectangle([edge, edge, size - edge - 1, size - edge - 1], outline=(216, 216, 226), width=max(2, size // 64))
    f = font(int(size * 0.46), True)
    gw = d.textlength("G", font=f)
    sw = d.textlength("/", font=f)
    x = (size - gw - sw * 0.8) / 2
    box = d.textbbox((0, 0), "G", font=f)
    y = (size - (box[3] - box[1])) / 2 - box[1]
    d.text((x, y), "G", font=f, fill=INK)
    d.text((x + gw - sw * 0.2, y), "/", font=f, fill=RED)
    image.save(out, "PNG", optimize=True)


def main(en_dir, fr_dir):
    en_dir, fr_dir = Path(en_dir), Path(fr_dir)
    missing = []
    for name in names():
        en, fr = en_dir / f"{name}.png", fr_dir / f"{name}.png"
        if not en.exists():
            missing.append(name)
            continue
        write(name, en, SHOTS)
        if fr.exists():
            same = ImageChops.difference(Image.open(en).convert("RGB"), Image.open(fr).convert("RGB")).getbbox() is None \
                if Image.open(en).size == Image.open(fr).size else False
            if not same:
                write(name, fr, SHOTS / "fr")
    social("en", en_dir / "network.png", ASSETS / "social.png")
    social("fr", (fr_dir / "network.png") if (fr_dir / "network.png").exists() else en_dir / "network.png",
           ASSETS / "social-fr.png")
    gemmie_logo(ASSETS / "gemmie.png")
    total = sum(p.stat().st_size for p in SHOTS.rglob("*.webp"))
    print(f"{len(names()) - len(missing)} pictures, {total // 1024} KB in all")
    if missing:
        print("missing:", ", ".join(missing))
        sys.exit(1)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
