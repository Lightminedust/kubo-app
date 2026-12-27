# -*- coding: utf-8 -*-
"""The pictures of kubo.gemmi-e.com and of the app's library, made from the app's own previews.

    python site/shots.py EN FR

EN and FR are two flat folders of previews in each language, named as in content.py (SCREENS and PICTURES).
Every picture the site uses is written to annexes/assets/shots as WebP: lossless at full size, so the small
type of the app stays sharp, and a lighter thumbnail in t/. The French copy goes to fr/ when it differs.
The pictures of the books go to the app's resources as PNG. The social cards and the Gemmie logo are drawn
here too. Needs Pillow.
"""
import re
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import content as C  # noqa: E402

ROOT = HERE.parent
ASSETS = ROOT / "annexes" / "assets"
SHOTS = ASSETS / "shots"
BOOKS = ROOT / "app" / "src" / "main" / "resources" / "com" / "kubo" / "library"
FULL_MAX = 1600
THUMB_W = 480

INK, DIM, LINE, RED, WHITE = (14, 17, 22), (91, 98, 112), (228, 231, 236), (255, 45, 85), (255, 255, 255)


def site_names():
    return {shot[0] for s in C.SCREENS for shot in s["shots"]} | set(C.PICTURES.values())


def book_names():
    """The pictures the two books ask for, under the names they use."""
    asked = set()
    for book in ("library", "news"):
        for lang in ("en", "fr"):
            asked.update(re.findall(r"^!\[.*?\]\((.+?)\.png\)", (BOOKS / lang / f"{book}.txt").read_text(encoding="utf-8"), re.M))
    return sorted(asked)


def fit(image, width):
    if image.width <= width:
        return image
    return image.resize((width, round(image.height * width / image.width)), Image.LANCZOS)


def write(name, source, folder):
    image = Image.open(source).convert("RGB")
    (folder / "t").mkdir(parents=True, exist_ok=True)
    fit(image, FULL_MAX).save(folder / f"{name}.webp", "WEBP", lossless=True, method=6)
    fit(image, THUMB_W).save(folder / "t" / f"{name}.webp", "WEBP", quality=82, method=6)


def same(a, b):
    a, b = Image.open(a).convert("RGB"), Image.open(b).convert("RGB")
    return a.size == b.size and ImageChops.difference(a, b).getbbox() is None


def font(size, weight=400, mono=False):
    f = ImageFont.truetype(str(HERE / "fonts" / ("JetBrainsMono.ttf" if mono else "InstrumentSans.ttf")), size)
    axes = f.get_variation_axes()
    f.set_variation_by_axes([weight] + [a["default"] for a in axes[1:]])
    return f


def social(lang, shot, out):
    """The card a link shows when it is shared: white, the words on the left, the Docker map in its window."""
    i = 0 if lang == "en" else 1
    W, H, k = 1200, 630, 2
    card = Image.new("RGB", (W * k, H * k), WHITE)
    d = ImageDraw.Draw(card)
    pic = Image.open(shot).convert("RGB")
    pic = pic.resize((840 * k, round(pic.height * 840 * k / pic.width)), Image.LANCZOS)
    x0, y0 = 590 * k, 96 * k
    mask = Image.new("L", pic.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, pic.width, pic.height], 14 * k, fill=255)
    card.paste(pic, (x0, y0), mask)
    f = font(44 * k, 700, True)
    d.text((64 * k, 78 * k), "Kubo", font=f, fill=INK)
    d.text((64 * k + d.textlength("Kubo", font=f), 78 * k), "_", font=f, fill=RED)
    words = C.T["hero_h1"][i].replace(", ", ",\n").replace("Your Linux server", "Your Linux\nserver").replace("Votre serveur Linux", "Votre serveur\nLinux")
    d.multiline_text((64 * k, 196 * k), words, font=font(66 * k, 600), fill=INK, spacing=10 * k)
    d.text((64 * k, 486 * k), C.T["facts"][i], font=font(22 * k), fill=DIM)
    d.text((64 * k, 536 * k), "kubo.gemmi-e.com", font=font(22 * k, 500, True), fill=DIM)
    out.parent.mkdir(parents=True, exist_ok=True)
    card.resize((W, H), Image.LANCZOS).save(out, "PNG", optimize=True)


def gemmie_logo(out, size=512):
    """G/ as the studio signs: for the search engines' knowledge of the studio."""
    image = Image.new("RGB", (size, size), WHITE)
    d = ImageDraw.Draw(image)
    f = font(int(size * 0.52), 700, True)
    gw, sw = d.textlength("G", font=f), d.textlength("/", font=f)
    x = (size - gw - sw * 0.8) / 2
    box = d.textbbox((0, 0), "G", font=f)
    y = (size - (box[3] - box[1])) / 2 - box[1]
    d.text((x, y), "G", font=f, fill=INK)
    d.text((x + gw - sw * 0.2, y), "/", font=f, fill=RED)
    image.save(out, "PNG", optimize=True)


def books(en_dir, fr_dir):
    """The library of the app shows the same screens: a palette of 256 colours is enough for them, at half the weight."""
    folder = BOOKS / "images"
    asked = book_names()
    for name in asked:
        en, fr = en_dir / f"{C.PICTURES[name]}.png", fr_dir / f"{C.PICTURES[name]}.png"
        for source, out in ((en, folder / f"{name}.png"), (fr, folder / "fr" / f"{name}.png")):
            if source is fr and same(en, fr):
                out.unlink(missing_ok=True)
                continue
            fit(Image.open(source).convert("RGB"), 1400).quantize(256, method=Image.Quantize.MAXCOVERAGE,
                                                                 dither=Image.Dither.NONE).save(out, "PNG", optimize=True)
    left = [p.name for p in folder.rglob("*.png") if p.stem not in asked]
    print(f"{len(asked)} pictures in the books, {sum(p.stat().st_size for p in folder.rglob('*.png')) // 1024} KB"
          + (f", no longer asked for: {', '.join(sorted(left))}" if left else ""))


def main(en_dir, fr_dir):
    en_dir, fr_dir = Path(en_dir), Path(fr_dir)
    wanted = sorted(site_names())
    missing = [f"{d.name}/{n}" for d in (en_dir, fr_dir) for n in wanted if not (d / f"{n}.png").exists()]
    if missing:
        sys.exit("missing: " + ", ".join(missing))
    for name in wanted:
        en, fr = en_dir / f"{name}.png", fr_dir / f"{name}.png"
        write(name, en, SHOTS)
        if not same(en, fr):
            write(name, fr, SHOTS / "fr")
    social("en", en_dir / "docker.png", ASSETS / "social.png")
    social("fr", fr_dir / "docker.png", ASSETS / "social-fr.png")
    gemmie_logo(ASSETS / "gemmie.png")
    left = sorted(p for p in SHOTS.rglob("*.webp") if p.stem not in wanted)
    for p in left:
        p.unlink()
    print(f"{len(wanted)} pictures on the site, {sum(p.stat().st_size for p in SHOTS.rglob('*.webp')) // 1024} KB, {len(left)} former ones removed")
    books(en_dir, fr_dir)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
