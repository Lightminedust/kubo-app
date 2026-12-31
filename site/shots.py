# -*- coding: utf-8 -*-
"""The pictures of kubo.gemmi-e.com, made from the app's own previews.

    python site/shots.py EN FR            the site
    python site/shots.py EN FR --books    the site, and the pictures of the app's own library

EN and FR are two flat folders of previews in each language, named as in content.py (SCREENS, LOOKS and
PICTURES). Previews drawn at twice their size keep the small type of the app sharp. Every picture goes to
annexes/assets/shots as WebP, at its own size, lossless or not, whichever is lighter; a thumbnail in t/. The
French copy goes to fr/ when it differs. The social cards and the Gemmie logo are drawn here too. Needs Pillow.
"""
import io
import re
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import content as C  # noqa: E402

ROOT = HERE.parent
ASSETS = ROOT / "annexes" / "assets"
SHOTS = ASSETS / "shots"
BOOKS = ROOT / "app" / "src" / "main" / "resources" / "com" / "kubo" / "library"
THUMB_W = 360

INK, DIM, VIOLET, RED, WHITE = (11, 11, 16), (97, 97, 111), (167, 54, 255), (255, 45, 85), (255, 255, 255)

# Parts of a picture, in pixels of a preview drawn at twice its size: name, picture, left, top, width, height.
CROPS = [
    ("home-network", "network-port-app", 676, 302, 1344, 756),
    ("home-docker", "docker", 108, 384, 1344, 756),
    ("home-databases", "databases-home", 72, 196, 1404, 790),
    ("home-files", "files-places", 712, 446, 1240, 698),
]
# Pictures of which only a part says something.
PART = {"databases-links": (40, 176, 1800, 1290)}
# The sign in the middle of each desktop: what tells one background from the other at a small size.
LOOK_PART = (742, 150, 1246, 935)

# The mark of Kubo, K and its cursor, on a grid of 513 by 303.
MARK_K = [(0, 0), (61, 0), (61, 135), (185, 0), (266, 0), (152, 117), (273, 303), (194, 303), (111, 160), (61, 211), (61, 303), (0, 303)]
MARK_CURSOR = (293, 227, 513, 303)


def site_names():
    shown = {shot[0] for s in C.SCREENS for shot in s["shots"]}
    return shown | set(C.PICTURES.values()) | {look[0] for look in C.LOOKS}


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


def lightest(image):
    """Flat drawings are lighter without loss, painted skies are not."""
    out = []
    for how in (dict(lossless=True, method=6), dict(quality=88, method=6)):
        data = io.BytesIO()
        image.save(data, "WEBP", **how)
        out.append(data.getvalue())
    return min(out, key=len)


def write(name, image, folder, thumb=None):
    (folder / "t").mkdir(parents=True, exist_ok=True)
    (folder / f"{name}.webp").write_bytes(lightest(image))
    fit(thumb or image, THUMB_W).save(folder / "t" / f"{name}.webp", "WEBP", quality=84, method=6)


def cut(image, left, top, width, height):
    return image.crop((left, top, min(image.width, left + width), min(image.height, top + height)))


def same(a, b):
    return a.size == b.size and ImageChops.difference(a, b).getbbox() is None


def font(size, weight=400, mono=False):
    f = ImageFont.truetype(str(HERE / "fonts" / ("JetBrainsMono.ttf" if mono else "Geist.ttf")), size)
    axes = f.get_variation_axes()
    f.set_variation_by_axes([weight] + [a["default"] for a in axes[1:]])
    return f


def mark(d, x, y, height, ink=INK):
    k = height / 303
    d.polygon([(x + a * k, y + b * k) for a, b in MARK_K], fill=ink)
    a, b, c, e = MARK_CURSOR
    d.rectangle([x + a * k, y + b * k, x + c * k, y + e * k], fill=VIOLET)


def social(lang, shot, out):
    """The card a link shows when it is shared: the mark, the title, the desktop."""
    i = 0 if lang == "en" else 1
    W, H, k = 1200, 630, 2
    card = Image.new("RGB", (W * k, H * k), WHITE)
    d = ImageDraw.Draw(card)
    pic = Image.open(shot).convert("RGB")
    pic = pic.resize((860 * k, round(pic.height * 860 * k / pic.width)), Image.LANCZOS)
    card.paste(pic, (560 * k, 84 * k))
    mark(d, 64 * k, 88 * k, 40 * k)
    words = ("Your Linux\nserver in one\nwindow", "Votre serveur\nLinux dans une\nseule fenêtre")[i]
    d.multiline_text((62 * k, 206 * k), words, font=font(62 * k, 600), fill=INK, spacing=8 * k)
    d.text((64 * k, 486 * k), C.T["facts"][i], font=font(21 * k), fill=DIM)
    d.text((64 * k, 526 * k), "kubo.gemmi-e.com", font=font(20 * k, 500, True), fill=INK)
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
        en, fr = (Image.open(d / f"{C.PICTURES[name]}.png").convert("RGB") for d in (en_dir, fr_dir))
        for image, out in ((en, folder / f"{name}.png"), (fr, folder / "fr" / f"{name}.png")):
            if image is fr and same(en, fr):
                out.unlink(missing_ok=True)
                continue
            fit(image, 1400).quantize(256, method=Image.Quantize.MAXCOVERAGE, dither=Image.Dither.NONE).save(out, "PNG", optimize=True)
    left = [p.name for p in folder.rglob("*.png") if p.stem not in asked]
    print(f"{len(asked)} pictures in the books, {sum(p.stat().st_size for p in folder.rglob('*.png')) // 1024} KB"
          + (f", no longer asked for: {', '.join(sorted(left))}" if left else ""))


def make(job):
    """One picture, in both languages when they differ."""
    name, source, box, dirs = job
    both = [Image.open(d / f"{source}.png").convert("RGB") for d in dirs]
    if box:
        both = [cut(image, *box) for image in both]
    for image, folder in zip(both, (SHOTS, SHOTS / "fr")):
        if folder != SHOTS and same(*both):
            for old in (folder / f"{name}.webp", folder / "t" / f"{name}.webp"):
                old.unlink(missing_ok=True)
            continue
        write(name, image, folder, cut(image, *LOOK_PART) if name in {look[0] for look in C.LOOKS} else None)
    return name


def main(en_dir, fr_dir, with_books):
    dirs = en_dir, fr_dir = Path(en_dir), Path(fr_dir)
    wanted = sorted(site_names())
    missing = [f"{d.name}/{n}" for d in dirs for n in wanted if not (d / f"{n}.png").exists()]
    if missing:
        sys.exit("missing: " + ", ".join(missing))
    jobs = [(n, n, PART.get(n), dirs) for n in wanted] + [(name, source, tuple(box), dirs) for name, source, *box in CROPS]
    with ProcessPoolExecutor(max_workers=6) as pool:
        made = set(pool.map(make, jobs))
    social("en", en_dir / "nav-home.png", ASSETS / "social.png")
    social("fr", fr_dir / "nav-home.png", ASSETS / "social-fr.png")
    gemmie_logo(ASSETS / "gemmie.png")
    left = sorted(p for p in SHOTS.rglob("*.webp") if p.stem not in made)
    for p in left:
        p.unlink()
    print(f"{len(made)} pictures on the site, {sum(p.stat().st_size for p in SHOTS.rglob('*.webp')) // 1024} KB, {len(left)} former ones removed")
    if with_books:
        books(en_dir, fr_dir)


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2], "--books" in sys.argv[3:])
