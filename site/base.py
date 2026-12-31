# -*- coding: utf-8 -*-
"""What every page of the site is made with: the words, the app's books, the pictures, the addresses."""
import html
import re
from pathlib import Path

import content as C

try:
    from PIL import Image
except ImportError:  # sizes are then read from the WebP header
    Image = None

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
OUT = ROOT / "annexes"
ASSETS = OUT / "assets"
SHOTS = ASSETS / "shots"
BOOKS = ROOT / "app" / "src" / "main" / "resources" / "com" / "kubo" / "library"
LANGS = ("en", "fr")


def esc(text):
    return html.escape(str(text), quote=True)


def pick(pair, lang):
    return pair[0] if lang == "en" else pair[1]


def t(key, lang):
    return pick(C.T[key], lang)


def app_version():
    for line in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines():
        if line.strip().startswith("appVersion="):
            return line.split("=", 1)[1].strip()
    raise SystemExit("appVersion missing from gradle.properties")


def vtuple(v):
    return tuple(int(x) for x in re.findall(r"\d+", v)[:3])


VERSION = app_version()
# True until the version that brings the marked lines and screens is the one that can be downloaded.
SOON = vtuple(VERSION)[:2] < C.NEXT


def slug(text):
    text = text.lower()
    for a, b in (("é", "e"), ("è", "e"), ("ê", "e"), ("à", "a"), ("ç", "c"), ("ô", "o"), ("î", "i"), ("û", "u")):
        text = text.replace(a, b)
    return re.sub(r"[^a-z0-9]+", "-", text).strip("-")


MONTHS = {"en": ["January", "February", "March", "April", "May", "June", "July", "August", "September",
                 "October", "November", "December"],
          "fr": ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre",
                 "novembre", "décembre"]}


def when(note, lang):
    parts = [int(p) for p in note.split("-")]
    month = MONTHS[lang][parts[1] - 1]
    if len(parts) == 3:
        return f"{parts[2]} {month} {parts[0]}"
    return f"{month} {parts[0]}"


NAMED = {"github": "GitHub", "sql": "SQL", "mongodb": "MongoDB", "nginx": "nginx", "redis": "Redis", "docker": "Docker"}
LETTERS = {"Ssh": "SSH", "Aes-256-gcm": "AES-256-GCM"}


def cap(text):
    """The books write their headings small, as the app does; the site starts them with a capital."""
    text = NAMED.get(text, text[:1].upper() + text[1:])
    first = re.match(r"[\w-]*", text)[0]
    return LETTERS.get(first, first) + text[len(first):]


# ---------------------------------------------------------------- the books

def read_book(name, lang):
    """The same markup Book.java reads: === chapter | note, # title, @ kicker, ## heading, - item,
    [ok] status, $ code, | table |, ![caption](picture), --- rule, // comment."""
    chapters, chapter, para = [], None, []

    def flush():
        if para:
            chapter["blocks"].append(("p", " ".join(para)))
            para.clear()

    def add(kind, value):
        flush()
        blocks = chapter["blocks"]
        if kind in ("code", "row", "item", "status") and blocks and blocks[-1][0] == kind + "s":
            blocks[-1][1].append(value)
        elif kind in ("code", "row", "item", "status"):
            blocks.append((kind + "s", [value]))
        else:
            blocks.append((kind, value))

    for raw in (BOOKS / lang / f"{name}.txt").read_text(encoding="utf-8").splitlines():
        line = raw.rstrip()
        if line.startswith("//"):
            continue
        if line.startswith("=== "):
            if chapter:
                flush()
            label, _, note = line[4:].partition("|")
            chapter = {"label": label.strip(), "note": note.strip(), "blocks": []}
            chapters.append(chapter)
            continue
        if chapter is None:
            continue
        if not line.strip():
            flush()
        elif line.startswith("# "):
            add("title", line[2:].strip())
        elif line.startswith("@ "):
            add("kicker", line[2:].strip())
        elif line.startswith("## "):
            add("heading", line[3:].strip())
        elif line.startswith("- "):
            add("item", line[2:].strip())
        elif re.match(r"\[(ok|warn|alert|no)\]\s", line):
            m = re.match(r"\[(ok|warn|alert|no)\]\s+(.*)", line)
            add("status", (m.group(1), m.group(2)))
        elif line.startswith("$ "):
            add("code", line[2:])
        elif line.startswith("|"):
            add("row", [c.strip() for c in line.strip().strip("|").split("|")])
        elif re.match(r"!\[(.*?)\]\((.+?)\)\s*$", line):
            m = re.match(r"!\[(.*?)\]\((.+?)\)\s*$", line)
            add("picture", (m.group(1), m.group(2)))
        elif line.strip() == "---":
            add("rule", None)
        else:
            para.append(line.strip())
    if chapter:
        flush()
    for ch in chapters:
        ch["title"] = next((v for k, v in ch["blocks"] if k == "title"), ch["label"])
        ch["kicker"] = next((v for k, v in ch["blocks"] if k == "kicker"), "")
    return chapters


def library_of(lang):
    chapters = read_book("library", lang)
    lead, instead = C.WRITE_TO[lang]
    changed = 0
    for ch in chapters:
        ch["id"] = slug(ch["label"])
        for i, (kind, value) in enumerate(ch["blocks"]):
            if kind == "p" and lead in value:
                ch["blocks"][i] = (kind, re.sub(re.escape(lead) + r"[^\]]+\]\(mailto:[^)]+\)", lambda m: instead, value))
                changed += 1
    if changed != 1:
        raise SystemExit(f"{lang}: the sentence of the library that gives an address by mail has changed, see WRITE_TO in content.py")
    return chapters


def releases_of(lang):
    return [{**ch, "released": vtuple(ch["label"]) <= vtuple(VERSION), "id": "v" + ch["label"].replace(".", "-")}
            for ch in read_book("news", lang)]


LIBRARY = {lang: library_of(lang) for lang in LANGS}
RELEASES = {lang: releases_of(lang) for lang in LANGS}
if len(LIBRARY["en"]) != len(LIBRARY["fr"]):
    raise SystemExit("the English and French libraries do not have the same chapters")


def questions(lang):
    out, q, answer = [], None, []
    for kind, value in LIBRARY[lang][-1]["blocks"]:
        if kind == "heading":
            if q:
                out.append((q, answer))
            q, answer = value, []
        elif kind == "p" and q:
            answer.append(value)
    if q:
        out.append((q, answer))
    extra = pick(C.EXTRA_QUESTIONS, lang)
    # the two questions people search for go before the last one, which says where to write
    return out[:-1] + [(a, [b]) for a, b in extra] + out[-1:]


SPAN = re.compile(r"\*\*(.+?)\*\*|`([^`]+)`|\[([^\]]+)\]\(([^)\s]+)\)")


def inline(text):
    out, i = [], 0
    for m in SPAN.finditer(text):
        out.append(esc(text[i:m.start()]))
        if m.group(1):
            out.append(f"<b>{esc(m.group(1))}</b>")
        elif m.group(2):
            out.append(f"<code>{esc(m.group(2))}</code>")
        else:
            out.append(f'<a href="{esc(m.group(4))}"{outside(m.group(4))}>{esc(m.group(3))}</a>')
        i = m.end()
    out.append(esc(text[i:]))
    return "".join(out)


def plain(text):
    return SPAN.sub(lambda m: m.group(1) or m.group(2) or m.group(3), text)


def outside(url):
    return ' target="_blank" rel="noopener"' if url.startswith("http") else ""


# ---------------------------------------------------------------- pictures

def size_of(path):
    if Image is not None:
        with Image.open(path) as im:
            return im.size
    data = path.read_bytes()[:64]
    if data[12:16] == b"VP8L":
        b = data[21:25]
        return 1 + (((b[1] & 0x3F) << 8) | b[0]), 1 + (((b[3] & 0xF) << 10) | (b[2] << 2) | ((b[1] & 0xC0) >> 6))
    if data[12:16] == b"VP8 ":
        return int.from_bytes(data[26:28], "little") & 0x3FFF, int.from_bytes(data[28:30], "little") & 0x3FFF
    raise SystemExit(f"cannot read the size of {path}")


_pics = {}


def pic(name, lang):
    """The picture for this language: the French copy when there is one."""
    name = C.PICTURES.get(Path(name).stem, Path(name).stem)
    if (name, lang) not in _pics:
        folder = SHOTS / "fr" if lang == "fr" and (SHOTS / "fr" / f"{name}.webp").exists() else SHOTS
        full, thumb = folder / f"{name}.webp", folder / "t" / f"{name}.webp"
        if not full.exists():
            raise SystemExit(f"missing picture {full}: run site/shots.py first")
        (w, h), (tw, th) = size_of(full), size_of(thumb)
        src = "/" + full.relative_to(OUT).as_posix()
        _pics[name, lang] = {"src": src, "thumb": "/" + thumb.relative_to(OUT).as_posix(),
                             "w": w, "h": h, "tw": tw, "th": th, "abs": C.SITE + src}
    return _pics[name, lang]


def img(name, lang, alt, thumb=False, lazy=True):
    p = pic(name, lang)
    src, w, h = (p["thumb"], p["tw"], p["th"]) if thumb else (p["src"], p["w"], p["h"])
    load = 'loading="lazy"' if lazy else 'fetchpriority="high"'
    return f'<img src="{src}" alt="{esc(alt)}" width="{w}" height="{h}" {load} decoding="async">'


def shot(name, lang, alt):
    """A picture of the app. A click opens it at its real size; without the script it opens the file."""
    return f'<a class="shot" href="{pic(name, lang)["src"]}">{img(name, lang, alt)}</a>'


# ---------------------------------------------------------------- addresses

PATHS = {"home": "", "screens": "screens.html", "library": "learn.html", "compare": "compare.html", "news": "news.html",
         "gemmie": "gemmie.html"}


def path(key, lang):
    return ("/" if lang == "en" else "/fr/") + PATHS[key]


# ---------------------------------------------------------------- small pieces

# The mark of Kubo: a K and its cursor.
MARK = ('<svg class="k" viewBox="0 0 513 303" aria-hidden="true"><path d="M0 0H61V135L185 0H266L152 117 273 303H194L111 160 61 211V303H0Z"/>'
        '<path class="c" d="M293 227H513V303H293Z"/></svg>')
CURSOR = '<i class="cur" aria-hidden="true"></i>'
GEMMIE = '<span class="g" aria-hidden="true">G<i>/</i></span>'
DOWN = '<svg class="arrow" viewBox="0 0 16 16" aria-hidden="true"><path d="M8 2v10M3.500 8 8 12.500 12.500 8"/></svg>'


def ended(text):
    """A heading with the cursor after its last word, never alone on a line."""
    head, _, last = text.rpartition(" ")
    return f'{esc(head)} <span class="last">{esc(last)}{CURSOR}</span>' if head else f'<span class="last">{esc(last)}{CURSOR}</span>'


def go(href, text):
    return f'<a class="go" href="{href}"{outside(href)}>{esc(text)}</a>'


def button(href, text, line=False):
    return f'<a class="btn{" line" if line else ""}" href="{href}"{outside(href)}>{esc(text)}</a>'


def soon(lang):
    return f' <em class="soon">{esc(t("next_version", lang))}</em>' if SOON else ""


def blocks_html(blocks, lang, pictures=True):
    out = []
    for kind, value in blocks:
        if kind == "heading":
            out.append(f"<h3>{inline(cap(value))}</h3>")
        elif kind == "p":
            out.append(f"<p>{inline(value)}</p>")
        elif kind == "items":
            out.append("<ul>" + "".join(f"<li>{inline(v)}</li>" for v in value) + "</ul>")
        elif kind == "statuss":
            out.append('<ul class="states">' + "".join(f'<li class="{s}">{inline(x)}</li>' for s, x in value) + "</ul>")
        elif kind == "codes":
            out.append("<pre>" + "\n".join(esc(v) for v in value) + "</pre>")
        elif kind == "rows":
            out.append('<div class="rows"><table><tbody>' + "".join(
                "<tr>" + "".join(f"<td>{inline(c)}</td>" for c in row) + "</tr>" for row in value) + "</tbody></table></div>")
        elif kind == "picture" and pictures:
            out.append(shot(value[1], lang, value[0]))
    return "\n".join(out)
