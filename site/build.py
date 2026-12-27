# -*- coding: utf-8 -*-
"""Builds kubo.gemmi-e.com into annexes/, the folder that is copied as it is to the web server.

    python site/build.py

Reads the words from site/content.py and site/compare.py, the release notes and the library from the app's own books
(app/src/main/resources/com/kubo/library), the version from gradle.properties, and the pictures made by
site/shots.py. Writes the English pages at the root, the French ones in fr/, and what search engines and
language models read: sitemap.xml, robots.txt, llms.txt, llms-full.txt, feed.xml.
"""
import datetime
import hashlib
import html
import json
import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import compare as V  # noqa: E402
import content as C  # noqa: E402

try:
    from PIL import Image
except ImportError:  # sizes are then read from the WebP header
    Image = None

ROOT = HERE.parent
OUT = ROOT / "annexes"
ASSETS = OUT / "assets"
SHOTS = ASSETS / "shots"
BOOKS = ROOT / "app" / "src" / "main" / "resources" / "com" / "kubo" / "library"
TODAY = datetime.date.today().isoformat()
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


VERSION = app_version()


def vtuple(v):
    return tuple(int(x) for x in re.findall(r"\d+", v)[:3])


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
        ch["pictures"] = [v for k, v in ch["blocks"] if k == "picture"]
    return chapters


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
            url = m.group(4)
            outside = url.startswith("http")
            rel = ' target="_blank" rel="noopener"' if outside else ""
            out.append(f'<a href="{esc(url)}"{rel}>{esc(m.group(3))}</a>')
        i = m.end()
    out.append(esc(text[i:]))
    return "".join(out)


def plain(text):
    return SPAN.sub(lambda m: m.group(1) or m.group(2) or m.group(3), text)


# ---------------------------------------------------------------- pictures

def size_of(path):
    if Image is not None:
        with Image.open(path) as im:
            return im.size
    data = path.read_bytes()[:64]
    if data[12:16] == b"VP8L":
        b = data[21:25]
        w = 1 + (((b[1] & 0x3F) << 8) | b[0])
        h = 1 + (((b[3] & 0xF) << 10) | (b[2] << 2) | ((b[1] & 0xC0) >> 6))
        return w, h
    raise SystemExit(f"cannot read the size of {path}")


_pics = {}


def pic(name, lang):
    """The picture for this language: the French copy when there is one."""
    name = C.PICTURES.get(Path(name).stem, Path(name).stem)
    key = (name, lang)
    if key not in _pics:
        folder = SHOTS / "fr" if lang == "fr" and (SHOTS / "fr" / f"{name}.webp").exists() else SHOTS
        full = folder / f"{name}.webp"
        if not full.exists():
            raise SystemExit(f"missing picture {full}: run site/shots.py first")
        w, h = size_of(full)
        tw, th = size_of(folder / "t" / f"{name}.webp")
        rel = full.relative_to(OUT).as_posix()
        _pics[key] = {"src": "/" + rel, "thumb": "/" + (folder / "t" / f"{name}.webp").relative_to(OUT).as_posix(),
                      "w": w, "h": h, "tw": tw, "th": th, "abs": C.SITE + "/" + rel}
    return _pics[key]


def img(name, lang, alt, thumb=False, lazy=True, extra=""):
    p = pic(name, lang)
    src, w, h = (p["thumb"], p["tw"], p["th"]) if thumb else (p["src"], p["w"], p["h"])
    load = ' loading="lazy"' if lazy else ' fetchpriority="high"'
    return (f'<img src="{src}" alt="{esc(alt)}" width="{w}" height="{h}"{load} decoding="async" '
            f'data-full="{p["src"]}"{extra}>')


# ---------------------------------------------------------------- small pieces

SIGNS = {
    "server": '<rect x="4" y="5" width="16" height="6"/><rect x="4" y="13" width="16" height="6"/><path d="M7 8h.01M7 16h.01M10 8h4M10 16h4"/>',
    "globe": '<circle cx="12" cy="12" r="8"/><ellipse cx="12" cy="12" rx="3.4" ry="8"/><path d="M4 12h16"/>',
    "users": '<circle cx="9" cy="9" r="3"/><path d="M3.5 19c.6-3.2 2.7-4.8 5.5-4.8s4.9 1.6 5.5 4.8M16 5.8a2.6 2.6 0 0 1 0 5M17.2 14.3c1.8.5 2.9 2 3.3 4.2"/>',
    "key": '<circle cx="7.6" cy="12" r="3.6"/><path d="M11.2 12H20v3.4M16.6 12v2.6"/>',
    "docker": '<rect x="3" y="12.5" width="5" height="5"/><rect x="9.5" y="12.5" width="5" height="5"/><rect x="16" y="12.5" width="5" height="5"/><rect x="9.5" y="6" width="5" height="5"/>',
    "database": '<ellipse cx="12" cy="6" rx="7" ry="2.6"/><path d="M5 6v12c0 1.4 3.1 2.6 7 2.6s7-1.2 7-2.6V6M5 12c0 1.4 3.1 2.6 7 2.6s7-1.2 7-2.6"/>',
    "apps": '<rect x="4" y="5" width="16" height="14"/><path d="M4 9.5h16M7 7.3h.01M9.6 7.3h.01"/>',
    "services": '<path d="M3 12h4l2.4-6 4.2 12 2.4-6h5"/>',
    "tasks": '<circle cx="12" cy="12" r="8"/><path d="M12 7.4V12l3.2 2"/>',
    "packages": '<path d="M12 3.6 19.6 7.6v8.8L12 20.4l-7.6-4V7.6zM4.4 7.600l7.6 4 7.6-4M12 11.6v8.800"/>',
    "files": '<path d="M3.5 18.500v-13h6l2 2.5h9v10.5z"/>',
    "editor": '<path d="M6 3.5h8l4 4v13H6zM14 3.5v4h4M9 12h6M9 15.5h4"/>',
    "git": '<circle cx="7" cy="6" r="2.2"/><circle cx="7" cy="18" r="2.2"/><circle cx="17" cy="9" r="2.2"/><path d="M7 8.2v7.600M17 11.2c0 3.6-4.400 3.2-8 5.4"/>',
    "servers": '<rect x="3" y="4.5" width="7.5" height="6"/><rect x="13.5" y="13.5" width="7.5" height="6"/><path d="M6.7 10.500v6h6.8"/>',
    "machines": '<rect x="5" y="5" width="14" height="14"/><rect x="9.5" y="9.5" width="5" height="5"/><path d="M9 2.5V5M15 2.5V5M9 19v2.5M15 19v2.5M2.500 9H5M2.5 15H5M19 9h2.5M19 15h2.5"/>',
    "logs": '<path d="M5 6h.01M5 12h.01M5 18h.01M9 6h11M9 12h11M9 18h7"/>',
    "tools": '<path d="M9 3.5v4M15 3.5v4M6 7.5h12v4a6 6 0 0 1-12 0zM12 17.5V21"/>',
    "library": '<path d="M5 4.5h10.500a2.5 2.500 0 0 1 2.5 2.500v12.5H7.500A2.5 2.500 0 0 1 5 17zM5 17a2.5 2.500 0 0 1 2.5-2.500H18"/>',
    "news": '<path d="M5.5 20.500V4.5h12l-2.7 3.700 2.7 3.800h-12"/>',
    "compare": '<rect x="3.5" y="5" width="7" height="14"/><rect x="13.5" y="5" width="7" height="14"/>',
    "screens": '<rect x="3.5" y="5" width="17" height="12"/><path d="M9 20.5h6M12 17v3.5"/>',
    "star": '<path d="m12 4 2.4 5 5.5.700-4 3.8 1 5.5-4.900-2.7L7.100 19l1-5.5-4-3.8 5.500-.7z"/>',
    "comment": '<path d="M4 5h16v10.5h-8.5L7 19.5v-4H4z"/>',
    "mail": '<rect x="3.5" y="5.5" width="17" height="13"/><path d="m4 6.5 8 6 8-6"/>',
    "go": '<path d="M5 12h13M13.5 7.500 18 12l-4.5 4.500"/>',
    "down": '<path d="M12 4v11.5M7.500 11l4.5 4.500 4.5-4.500M5 20h14"/>',
}
TONES = {"screens": "cyan", "library": "violet", "news": "green", "compare": "amber", "gemmie": "red"}


def sign(name, tone=None, boxed=False):
    if name == "gemmie":
        return f'<span class="sign box g" aria-hidden="true">G<i>/</i></span>'
    svg = f'<svg viewBox="0 0 24 24" aria-hidden="true" class="ico">{SIGNS[name]}</svg>'
    if boxed:
        return f'<span class="sign box t-{tone or "ink"}">{svg}</span>'
    return svg.replace('class="ico"', f'class="ico t-{tone}"') if tone else svg


NAMED = {"github": "GitHub", "sql": "SQL", "mongodb": "MongoDB", "nginx": "nginx", "redis": "Redis", "docker": "Docker"}


def cap(text):
    """The books write their headings small, as the app does; the site starts them with a capital."""
    return NAMED.get(text, text[:1].upper() + text[1:])


def go(href, text, outside=False, cls="go"):
    rel = ' target="_blank" rel="noopener"' if outside else ""
    return f'<a class="{cls}" href="{href}"{rel}>{esc(text)}{sign("go")}</a>'


def status(state, text, lang, tag="li"):
    return f'<{tag} class="st {state}"><span>{inline(text)}</span></{tag}>'


def g_word():
    return '<span class="gw">GEMMIE<i>/</i></span>'


def window(name, lang, cap, lazy=True, tag="figure"):
    """A picture of the app, in its window; its words under it."""
    return f'<{tag} class="shot"><div class="window">{img(name, lang, cap, lazy=lazy)}</div><figcaption>{esc(cap)}</figcaption></{tag}>'


def blocks_html(blocks, lang, skip=("title", "kicker"), heading="h3", frames=True):
    out, statuses = [], False
    for kind, value in blocks:
        if kind in skip:
            continue
        if kind == "heading":
            out.append(f"<{heading}>{inline(cap(value))}</{heading}>")
        elif kind == "p":
            out.append(f"<p>{inline(value)}</p>")
        elif kind == "items":
            out.append('<ul class="dash">' + "".join(f"<li>{inline(v)}</li>" for v in value) + "</ul>")
        elif kind == "statuss":
            out.append('<ul class="states">' + "".join(status(s, x, lang) for s, x in value) + "</ul>")
        elif kind == "codes":
            out.append('<pre class="cmds">' + "\n".join(f"<span>$</span> {esc(v)}" for v in value) + "</pre>")
        elif kind == "rows":
            out.append('<table class="rows"><tbody>' + "".join(
                "<tr>" + "".join(f"<td>{inline(c)}</td>" for c in row) + "</tr>" for row in value) + "</tbody></table>")
        elif kind == "picture":
            if frames:
                out.append(window(value[1], lang, value[0]))
        elif kind == "rule":
            out.append("<hr>")
    return "\n".join(out)


# ---------------------------------------------------------------- the page around everything

PATHS = {"home": "", "screens": "screens.html", "library": "learn.html", "compare": "compare.html", "news": "news.html",
         "gemmie": "gemmie.html"}


def path(key, lang):
    return ("/" if lang == "en" else "/fr/") + PATHS[key]


def both(key):
    return {lang: path(key, lang) for lang in LANGS}


def asset_url(name):
    data = (ASSETS / name).read_bytes()
    return f"/assets/{name}?v={hashlib.sha1(data).hexdigest()[:10]}"


def page(lang, paths, title, desc, body, graph, robots="index, follow, max-image-preview:large", home=True, active=None):
    here = paths[lang]
    canonical = C.SITE + here
    og_image = C.SITE + ("/assets/social.png" if lang == "en" else "/assets/social-fr.png")
    alt = {"en": paths["en"], "fr": paths["fr"]}
    # the language kept, or the browser's the first time; and the addresses of the former site
    first = "document.documentElement.classList.add('js');"
    if home:
        first += (
            "(function(){var h=document.documentElement.lang,a=" + json.dumps(alt) + ","
            "q=/[?&]lang=(en|fr)\\b/.exec(location.search),w=q&&q[1],s=null,k=1;"
            "try{s=localStorage.getItem('kubo-lang');if(w)localStorage.setItem('kubo-lang',w);}catch(e){k=0;}"
            "if(!w&&k)w=s||(h==='en'&&/^fr\\b/i.test(navigator.language||'')?'fr':null);"
            "if(w&&w!==h)location.replace(a[w]+location.hash);})();")
    ld = json.dumps({"@context": "https://schema.org", "@graph": graph}, ensure_ascii=False, indent=1).replace("</", "<\\/")
    hreflang = "" if not home else (
        f'<link rel="alternate" hreflang="en" href="{C.SITE}{paths["en"]}">\n'
        f'<link rel="alternate" hreflang="fr" href="{C.SITE}{paths["fr"]}">\n'
        f'<link rel="alternate" hreflang="x-default" href="{C.SITE}{paths["en"]}">\n')
    feed = path("home", lang) + "feed.xml"
    root = path("home", lang)

    def nav_link(key):
        current = ' aria-current="page"' if key == active else ""
        return f'<a href="{path(key, lang)}"{current}>{esc(t("nav_" + key, lang))}</a>'

    langs = "".join(
        f'<a href="{paths[code]}" hreflang="{code}" lang="{code}" data-lang-to="{code}"'
        f'{" aria-current=" + chr(34) + "true" + chr(34) if code == lang else ""}>{code.upper()}</a>' for code in LANGS)
    where = "" if not active else (
        f'<span class="where" aria-hidden="true"><span class="wire"></span>{sign(active, TONES[active], True)}'
        f'<b>{esc(t("nav_" + active, lang))}</b></span>')
    bar = f"""<a class="skip" href="#main">{esc(t('skip', lang))}</a>
<header class="bar"><div class="wrap">
  <a class="wordmark" href="{root}" aria-label="Kubo">Kubo<i>_</i></a>{where}
  <nav class="nav" aria-label="Kubo">
    {nav_link('screens')}
    {nav_link('library')}
    {nav_link('compare')}
    {nav_link('news')}
    {nav_link('gemmie')}
    <span class="langs">{langs}</span>
  </nav>
  <a class="btn small" href="#download">{esc(t('nav_download', lang))}</a>
  <button class="menu" type="button" aria-expanded="false" aria-label="{esc(t('menu', lang))}"><i></i><i></i></button>
</div></header>"""

    def foot_link(href, text, outside=False):
        rel = ' target="_blank" rel="noopener"' if outside else ""
        return f'<li><a href="{href}"{rel}>{esc(text)}</a></li>'

    footer = f"""<footer><div class="wrap">
  <div class="foot-grid">
    <div class="foot-brand"><a class="wordmark" href="{root}" aria-label="Kubo">Kubo<i>_</i></a>
      <p>{esc(t('foot_product', lang))}</p></div>
    <div><h2>Kubo</h2><ul>
      {foot_link(path('screens', lang), t('nav_screens', lang))}
      {foot_link(path('library', lang), t('nav_library', lang))}
      {foot_link(path('library', lang) + '#questions', t('questions', lang))}
      {foot_link(path('compare', lang), t('nav_compare', lang))}
      {foot_link(path('news', lang), t('nav_news', lang))}
    </ul></div>
    <div><h2>Gemmie</h2><ul>
      {foot_link(path('gemmie', lang), t('maker_story', lang))}
      {foot_link(C.STUDIO, 'gemmi-e.com', True)}
      {foot_link(C.REDDIT, 'r/Gemmie', True)}
      {foot_link(C.YOUTUBE, 'YouTube @gemmie_a', True)}
      {foot_link(C.MAILTO, C.EMAIL)}
    </ul></div>
    <div><h2>{esc(t('foot_code', lang))}</h2><ul>
      {foot_link(C.GITHUB, 'GitHub', True)}
      {foot_link(C.SOURCE, t('foot_source', lang), True)}
      {foot_link(C.RELEASES, t('foot_releases', lang), True)}
      {foot_link(C.ISSUES, t('foot_issues', lang), True)}
      {foot_link(feed, t('foot_feed', lang))}
    </ul></div>
  </div>
  <div class="foot-legal"><p>{esc(t('foot_counter', lang))}</p><p>{esc(t('foot_ip', lang))}</p></div>
</div></footer>
<dialog class="zoom" id="zoom"><img alt=""><p></p></dialog>
{download_dialog(lang)}"""

    return f"""<!DOCTYPE html>
<html lang="{lang}" data-version="{VERSION}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{esc(title)}</title>
<meta name="description" content="{esc(desc)}">
<meta name="robots" content="{robots}">
<link rel="canonical" href="{canonical}">
{hreflang}<meta name="theme-color" content="#ffffff">
<meta name="color-scheme" content="light">
<meta name="author" content="Gemmie">
<meta name="application-name" content="Kubo">
<meta name="keywords" content="{esc(t('keywords', lang))}">
<meta property="og:type" content="website">
<meta property="og:site_name" content="Kubo">
<meta property="og:title" content="{esc(title)}">
<meta property="og:description" content="{esc(desc)}">
<meta property="og:url" content="{canonical}">
<meta property="og:image" content="{og_image}">
<meta property="og:image:width" content="1200">
<meta property="og:image:height" content="630">
<meta property="og:image:alt" content="{esc(t('og_alt', lang))}">
<meta property="og:locale" content="{'en_US' if lang == 'en' else 'fr_FR'}">
<meta property="og:locale:alternate" content="{'fr_FR' if lang == 'en' else 'en_US'}">
<meta name="twitter:card" content="summary_large_image">
<meta name="twitter:title" content="{esc(title)}">
<meta name="twitter:description" content="{esc(desc)}">
<meta name="twitter:image" content="{og_image}">
<meta name="twitter:image:alt" content="{esc(t('og_alt', lang))}">
<link rel="icon" href="/favicon.ico" sizes="any">
<link rel="icon" type="image/png" sizes="32x32" href="/assets/icons/favicon-32x32.png">
<link rel="icon" type="image/png" sizes="16x16" href="/assets/icons/favicon-16x16.png">
<link rel="apple-touch-icon" href="/assets/icons/apple-touch-icon.png">
<link rel="manifest" href="/site.webmanifest">
<link rel="alternate" type="application/atom+xml" title="Kubo" href="{feed}">
<link rel="preload" href="/assets/fonts/instrument-sans.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="{asset_url('site.css')}">
<script>{first}</script>
<script type="application/ld+json">
{ld}
</script>
<script src="{asset_url('site.js')}" defer onerror="document.documentElement.classList.remove('js')"></script>
</head>
<body{f' data-page="{active}"' if active else ''}>
{bar}
<main id="main">
{body}
</main>
{footer}
</body>
</html>
"""


# ---------------------------------------------------------------- structured data

def org(lang):
    return {
        "@type": "Organization", "@id": C.SITE + "/#gemmie", "name": "Gemmie", "alternateName": "GEMMIE/",
        "url": C.STUDIO, "email": C.EMAIL,
        "logo": {"@type": "ImageObject", "url": C.SITE + "/assets/gemmie.png", "width": 512, "height": 512},
        "description": pick(("Digital architecture studio: web and mobile apps, e-commerce, APIs, Linux servers, "
                             "AI integration, technical audits.",
                             "Studio d'architecture numérique : apps web et mobiles, e-commerce, API, serveurs Linux, "
                             "intégration d'IA, audits techniques."), lang),
        "founder": {"@type": "Person", "name": "Awassi Nell Damas"},
        "address": {"@type": "PostalAddress", "addressLocality": "Kigali", "addressCountry": "RW"},
        "sameAs": [C.REDDIT, C.YOUTUBE, C.OWNER_GITHUB],
    }


def website():
    return {"@type": "WebSite", "@id": C.SITE + "/#website", "url": C.SITE + "/", "name": "Kubo",
            "inLanguage": ["en", "fr"], "publisher": {"@id": C.SITE + "/#gemmie"}}


def software(lang, releases):
    first = releases[-1]["note"]
    out = [r for r in releases if r["released"]]
    return {
        "@type": "SoftwareApplication", "@id": C.SITE + "/#kubo", "name": "Kubo",
        "description": t("description", lang), "url": C.SITE + path("home", lang),
        "applicationCategory": "DeveloperApplication",
        "applicationSubCategory": pick(("Linux server management", "Administration de serveurs Linux"), lang),
        "operatingSystem": "Windows 10, Windows 11, macOS, Linux",
        "softwareVersion": VERSION, "datePublished": first,
        "dateModified": out[0]["note"] if out else first,
        "releaseNotes": C.SITE + path("news", lang),
        "downloadUrl": C.RELEASES, "installUrl": C.SITE + path("home", lang) + "#download",
        "softwareRequirements": pick(("An SSH account on a Linux server", "Un compte SSH sur un serveur Linux"), lang),
        "isAccessibleForFree": True, "inLanguage": ["en", "fr"],
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "USD",
                   "availability": "https://schema.org/InStock"},
        "image": C.SITE + ("/assets/social.png" if lang == "en" else "/assets/social-fr.png"),
        "screenshot": [{"@type": "ImageObject", "url": pic(SCREEN[s]["shots"][0][0], lang)["abs"],
                        "caption": pick(SCREEN[s]["shots"][0][1:], lang)} for s in C.STAGE],
        "featureList": [pick(sc["line"], lang) for sc in C.SCREENS],
        "author": {"@id": C.SITE + "/#gemmie"}, "publisher": {"@id": C.SITE + "/#gemmie"},
        "sameAs": [C.GITHUB, C.SOURCE],
    }


def crumbs(lang, name, here):
    return {"@type": "BreadcrumbList", "itemListElement": [
        {"@type": "ListItem", "position": 1, "name": "Kubo", "item": C.SITE + path("home", lang)},
        {"@type": "ListItem", "position": 2, "name": name, "item": C.SITE + here}]}


# ---------------------------------------------------------------- the books, cut

SCREEN = {s["id"]: s for s in C.SCREENS}


def releases_of(lang):
    out = []
    for ch in read_book("news", lang):
        released = vtuple(ch["label"]) <= vtuple(VERSION)
        out.append({**ch, "released": released, "id": "v" + ch["label"].replace(".", "-")})
    return out


def questions(lang):
    book = LIBRARY[lang][-1]
    out, q, answer = [], None, []
    for kind, value in book["blocks"]:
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


# ---------------------------------------------------------------- the download window

def download_dialog(lang):
    """The one way to download, on every page: the system first, then the file, then what to do with it."""
    mb = (lambda x: x.replace(".", ",") + " Mo") if lang == "fr" else (lambda x: x + " MB")

    def get(kind_label, title, key, lead, href, size_text):
        return (f'<li class="get{" lead" if lead else ""}"><div><b>{esc(title)}</b><span>{esc(kind_label)}</span></div>'
                f'<span class="count" data-count="{key}" hidden></span><span class="size" data-size="{key}">{size_text}</span>'
                f'<a class="btn{"" if lead else " line"}" href="{href}" data-explain="{key}">{esc(t("get", lang))}</a></li>')

    def system(key, name, sub):
        return (f'<button type="button" role="tab" id="tab-{key}" data-tab="{key}" aria-controls="pane-{key}" '
                f'aria-selected="false"><b>{name}</b><span>{esc(t(sub, lang))}</span></button>')

    return f"""<dialog class="getbox" id="download" aria-labelledby="get-title">
  <div class="get-head"><h2 id="get-title">{esc(t('dl_title', lang))} <span data-version>v{VERSION}</span></h2>
    <button class="x" type="button" aria-label="{esc(t('close', lang))}">×</button>
    <p>{esc(t('get_free', lang))}<span data-dl-total hidden>, <b data-dl-total-n></b> {esc(t('dl_total', lang))}</span></p></div>
  <div class="systems" role="tablist">
    {system('win', 'Windows', 'sys_win')}{system('mac', 'macOS', 'sys_mac')}{system('linux', 'Linux', 'sys_linux')}
  </div>
  <div class="files">
    <div id="pane-win" role="tabpanel" aria-labelledby="tab-win" hidden>
      <ul>
        {get(t('installer', lang), 'Kubo-Setup.exe', 'exe', True, '/download/Kubo-Setup.exe', mb('89.9'))}
        {get(t('portable', lang), 'Kubo-windows-portable.zip', 'zip', False, '/download/Kubo-windows-portable.zip', mb('88.2'))}
        {get(t('msi', lang), 'Kubo.msi', 'msi', False, C.MSI, mb('89.3'))}
        <li class="get" data-winget-card hidden><code data-winget-command>winget install Gemmie.Kubo</code><button class="btn line" type="button" data-copy="[data-winget-command]" data-explain="winget">{esc(t('copy', lang))}</button></li>
      </ul>
      <p class="note">{t('win_note', lang)}</p>
    </div>
    <div id="pane-mac" role="tabpanel" aria-labelledby="tab-mac" hidden>
      <ul>
        {get('Apple silicon: M1, M2, M3, M4', 'Kubo-macos-aarch64.dmg', 'macarm', True, C.MAC_ARM, mb('91.5'))}
        {get('Intel', 'Kubo-macos-x86_64.dmg', 'macintel', False, C.MAC_INTEL, mb('92.9'))}
      </ul>
      <p class="note">{t('mac_note', lang)}</p>
    </div>
    <div id="pane-linux" role="tabpanel" aria-labelledby="tab-linux" hidden>
      <ul>
        {get('Debian, Ubuntu', '.deb', 'deb', True, '/download/kubo_amd64.deb', mb('71.0'))}
        {get('Fedora, RHEL, openSUSE', '.rpm', 'rpm', False, '/download/kubo.x86_64.rpm', mb('71.1'))}
        {get(t('any_distro', lang), '.tar.gz', 'targz', False, '/download/Kubo-linux-x86_64.tar.gz', mb('90.2'))}
      </ul>
      <p class="note">{t('linux_note', lang)}</p>
    </div>
  </div>
  <div class="after" hidden>
    <p class="started">{esc(t('started', lang))}<span class="size"></span></p>
    <h3></h3><span class="kind" hidden></span><ol></ol>
    <div class="thanks"><p>{esc(t('ask_after', lang))}</p>{ask_links(lang, True)}</div>
    <button class="back" type="button" data-back>‹ {esc(t('other_files', lang))}</button>
  </div>
  <p class="get-foot"><a href="{C.RELEASES}" target="_blank" rel="noopener">{esc(t('dl_other', lang))}</a></p>
</dialog>"""


def ask_links(lang, short=False):
    """The three ways to answer: a star, a comment, a mail."""
    ways = [("star", "ask_star", t("ask_star_sub", lang), C.GITHUB, True), ("comment", "ask_comment", t("ask_comment_sub", lang), C.COMMENT, True),
            ("mail", "ask_mail", C.EMAIL, C.MAILTO, False)]
    out = []
    for name, key, sub, href, outside in ways:
        rel = ' target="_blank" rel="noopener"' if outside else ""
        out.append(f'<li><a href="{href}"{rel}>{sign(name)}<b>{esc(t(key, lang))}</b>{"" if short else f"<span>{esc(sub)}</span>"}</a></li>')
    return f'<ul class="ways{" short" if short else ""}">{"".join(out)}</ul>'


def ask(lang):
    return f"""<div class="ask"><h2>{esc(t('ask_h2', lang))}</h2>
  <p>{esc(t('ask_p', lang))}</p>
  {ask_links(lang)}</div>"""


# ---------------------------------------------------------------- the drawing of the home page

def server_map(lang):
    """A small server, drawn part by part: each group is what one command gives. Complete without a script."""
    w = lambda k: esc(pick(C.MAP_WORDS[k], lang))

    def chip(x, y, port, tone, wide=46):
        return (f'<g class="chip {tone}"><rect x="{x}" y="{y - 13}" width="{wide}" height="26" rx="3"/>'
                f'<text x="{x + wide / 2}" y="{y + 5}" text-anchor="middle">{port}</text></g>')

    def crate(x, y, name, load, wide=100):
        bars = "".join(f'<rect class="{"full" if i < load else "void"}" x="{x + 12 + i * 7}" y="{y + 31}" width="4" height="7"/>' for i in range(11))
        return (f'<g class="crate"><rect x="{x}" y="{y}" width="{wide}" height="48" rx="3"/><text x="{x + 12}" y="{y + 21}">{name}</text>{bars}</g>')

    wire = lambda d, cls="": f'<path class="wire {cls}" pathLength="1" d="{d}"/>'
    dot = lambda x, y, cls="": f'<circle class="node {cls}" cx="{x}" cy="{y}" r="4"/>'
    return f"""<svg class="map" viewBox="0 0 580 520" role="img" aria-label="{esc(t('map_alt', lang))}">
<g class="net"><circle cx="60" cy="52" r="38"/><ellipse cx="60" cy="52" rx="16" ry="38"/><path d="M22 52h76M28 32h64M28 72h64"/>
  <text class="name" x="114" y="48">{w('internet')}</text><text class="dim" x="114" y="68">{w('ways')}</text></g>
<g data-part="ufw">{wire('M60 90V134', 'mag')}
  <path class="shield" d="M60 136l19 7v13c0 11-8 18-19 23-11-5-19-12-19-23v-13z"/><path class="tick" d="M52 157l6 6 11-12"/>
  <text class="name gre" x="92" y="154">ufw</text><text class="dim" x="92" y="173">{w('allowed')}</text>
  <path class="horizon" d="M270 158H574"/><text class="dim" x="574" y="150" text-anchor="end">{w('server')} shop-01</text>
  {wire('M60 180V254H104', 'gre')}{wire('M60 254V424H104', 'gre')}<path class="wire shut" d="M60 424V492H104"/></g>
<g data-part="ss">{dot(60, 254)}{chip(104, 254, 443, 'amb')}{dot(60, 424)}{chip(104, 424, 22, 'amb')}
  {chip(104, 492, 3306, 'shut')}<text class="dim" x="162" y="497">mysql, {w('closed')}</text><path class="no" d="M76 486l12 12M88 486l-12 12"/>
  {chip(294, 254, 3000, 'gre')}{chip(466, 254, 5432, 'gre')}{chip(367, 326, 6379, 'gre')}</g>
<g data-part="docker">{crate(174, 230, 'nginx', 3)}{crate(340, 230, 'shop-api', 7)}{crate(340, 339, 'redis', 4)}
  <g class="base"><path d="M530 238v32c0 4 9 8 20 8s20-4 20-8v-32"/><ellipse cx="550" cy="238" rx="20" ry="8"/><path d="M530 254c0 4 9 8 20 8s20-4 20-8"/></g>
  <text x="574" y="301" text-anchor="end">postgres</text></g>
<g data-part="inspect">{wire('M150 254H174', 'amb')}{wire('M274 254H294', 'gre')}{wire('M440 254H466', 'gre')}{wire('M512 254H530', 'gre')}{wire('M390 278V313', 'gre')}
  {wire('M550 310V336', 'vio')}<g class="disk"><rect x="534" y="336" width="32" height="20" rx="3"/><path d="M540 350h12"/></g><text class="dim" x="574" y="376" text-anchor="end">shop-data</text></g>
<g data-part="people">{wire('M150 424H196', 'amb')}
  <g class="lock"><circle cx="207" cy="424" r="8"/><path d="M215 424h19v8M226 424v6"/></g>{wire('M240 424H268', 'cya')}
  <g class="face"><rect x="268" y="404" width="40" height="40" rx="4"/><path d="M280 419v5M296 419v5M281 433h14"/></g><text class="name" x="288" y="464" text-anchor="middle">alex</text>
  {wire('M308 424H452', 'amb')}<text class="dim" x="380" y="414" text-anchor="middle">sudo</text>
  <path class="hex" d="M478 398l23 13v26l-23 13-23-13v-26z"/><text class="amb big" x="478" y="431" text-anchor="middle">#</text><text class="name" x="512" y="430">root</text></g>
</svg>"""


# ---------------------------------------------------------------- the home page

def home(lang):
    n = len(C.SCREENS)
    commands = "".join(f'<button type="button" data-lit="{key}">{esc(cmd)}</button>' for key, cmd in C.COMMANDS)
    tabs, figures = [], []
    for i, sid in enumerate(C.STAGE):
        s = SCREEN[sid]
        name, cap = C.STAGE_SHOT.get(sid, s["shots"][0][0]), pick(s["line"], lang)
        tabs.append(f'<a role="tab" href="{path("screens", lang)}#{sid}" data-stage="{sid}" aria-selected="{"true" if i == 0 else "false"}">'
                    f'{sign(s["sign"], s["tone"])}<span>{esc(pick(s["name"], lang))}</span></a>')
        figures.append(f'<figure class="shot" data-stage-of="{sid}"{"" if i == 0 else " hidden"}><div class="window">'
                       f'{img(name, lang, cap, lazy=i > 0)}</div><figcaption>{esc(cap)}</figcaption></figure>')
    three = "".join(f"<div><h3>{esc(a)}</h3><p>{esc(b)}</p></div>" for a, b in pick(C.T["three"], lang))
    body = f"""<section class="hero"><div class="wrap">
  <div class="hero-words">
    <a class="fresh" href="{path('news', lang)}"><span></span>{esc(t('hero_new', lang).format(v='.'.join(VERSION.split('.')[:2])))}</a>
    <h1>{esc(t('hero_h1', lang))}</h1>
    <p class="lede">{esc(t('hero_lede', lang))}</p>
    <div class="cta"><a class="btn" href="#download" data-get="{esc(json.dumps({k: t('get_' + k, lang) for k in ('win', 'mac', 'linux')}))}">{sign('down')}<span>{esc(t('get', lang))}</span></a>
      {go(path('screens', lang), t('see_screens', lang))}</div>
    <p class="facts">{esc(t('facts', lang))}</p>
  </div>
  <div class="hero-map">
    <p class="prompt" aria-hidden="true"><span>$</span> <code></code><i></i></p>
    {server_map(lang)}
    <div class="commands">{commands}</div>
  </div>
</div></section>
<section class="stage" id="screens"><div class="wrap">
  <div class="top"><h2>{esc(t('stage_h2', lang))}</h2>{go(path('screens', lang), t('stage_all', lang).format(n=n))}</div>
  <div class="tabs" role="tablist">{''.join(tabs)}</div>
  {''.join(figures)}
</div></section>
<section class="three"><div class="wrap">{three}</div></section>
<section class="versus"><div class="wrap"><div><h2>{esc(t('versus_h2', lang))}</h2><p>{esc(t('versus_p', lang))}</p></div>
  {go(path('compare', lang), t('versus_go', lang), cls='btn line')}</div></section>
<section class="maker" id="gemmie"><div class="wrap">
  <div><h2>{esc(t('maker_h2', lang))}</h2><p>{esc(t('maker_p', lang))}</p>
    <p class="links">{go(path('gemmie', lang), t('maker_story', lang))}{go(C.STUDIO, t('maker_site', lang), True)}</p></div>
  {ask(lang)}
</div></section>"""
    return page(lang, both("home"), t("title", lang), t("description", lang), body, [org(lang), website(), software(lang, RELEASES[lang])])


# ---------------------------------------------------------------- the screens

def side(lang, groups, label):
    """The list on the left of a page read one part at a time."""
    out = []
    for name, links in groups:
        out.append(f'<p>{esc(name)}</p><ul>' + "".join(f'<li><a href="#{i}" data-pane-link="{i}">{icon}{esc(text)}</a></li>' for i, icon, text in links) + "</ul>")
    return f'<nav class="side" aria-label="{esc(label)}">{"".join(out)}</nav>'


def turn(lang, before, after):
    """The way to the part before and the one after."""
    a = f'<a href="#{before[0]}" rel="prev"><span>{esc(t("prev", lang))}</span>{esc(before[1])}</a>' if before else "<i></i>"
    b = f'<a href="#{after[0]}" rel="next"><span>{esc(t("next", lang))}</span>{esc(after[1])}</a>' if after else "<i></i>"
    return f'<div class="turn">{a}{b}</div>'


def screens_page(lang):
    fr = lang == "fr"
    n = len(C.SCREENS)
    groups = [(pick(name, lang), [(s["id"], sign(s["sign"], s["tone"]), pick(s["name"], lang)) for s in C.SCREENS if s["group"] == key])
              for key, name in C.GROUPS]
    panes = []
    for i, s in enumerate(C.SCREENS):
        shots = s["shots"]
        big = window(shots[0][0], lang, pick(shots[0][1:], lang), lazy=i > 0)
        thumbs = ""
        if len(shots) > 1:
            buttons = []
            for j, shot in enumerate(shots):
                p, cap = pic(shot[0], lang), pick(shot[1:], lang)
                buttons.append(f'<a href="{p["src"]}" data-w="{p["w"]}" data-h="{p["h"]}" data-cap="{esc(cap)}"{" aria-current=" + chr(34) + "true" + chr(34) if j == 0 else ""}>'
                               f'<img src="{p["thumb"]}" alt="{esc(cap)}" width="{p["tw"]}" height="{p["th"]}" loading="lazy" decoding="async"></a>')
            thumbs = f'<div class="thumbs">{"".join(buttons)}</div>'
        does = "".join(f"<li>{esc(x)}</li>" for x in pick(s["does"], lang))
        sends = f'<div><h3>{esc(t("sends", lang))}</h3><pre class="cmds">' + "\n".join(f"<span>$</span> {esc(c)}" for c in s["sends"]) + "</pre></div>" if s["sends"] else ""
        near = lambda k: (C.SCREENS[k]["id"], pick(C.SCREENS[k]["name"], lang)) if 0 <= k < n else None
        chapter = LIBRARY[lang][s["lib"]]["id"]
        panes.append(f"""<section class="pane" id="{s['id']}" data-pane>
  <h2>{esc(pick(s['name'], lang))}</h2><p class="lede">{esc(pick(s['line'], lang))}</p>
  <div class="gallery">{big}{thumbs}</div>
  <div class="cols"><div><h3>{esc(t('does', lang))}</h3><ul class="dash">{does}</ul></div>{sends}</div>
  <p class="links">{go(path('library', lang) + '#' + chapter, t('more_library', lang))}</p>
  {turn(lang, near(i - 1), near(i + 1))}
</section>""")
    body = f"""<div class="wrap split">
  {side(lang, groups, t('nav_screens', lang))}
  <div class="panes" data-panes><h1 class="quiet">{esc(t('screens_h1', lang))}</h1>
{chr(10).join(panes)}
  </div>
</div>"""
    here = path("screens", lang)
    return page(lang, both("screens"), t("screens_title", lang), t("screens_desc", lang).format(n=n), body,
                [org(lang), website(), crumbs(lang, t("nav_screens", lang), here),
                 {"@type": "ItemList", "name": t("screens_title", lang), "itemListElement": [
                     {"@type": "ListItem", "position": i + 1, "name": pick(s["name"], lang), "description": pick(s["line"], lang),
                      "url": C.SITE + here + "#" + s["id"]} for i, s in enumerate(C.SCREENS)]}], active="screens")


# ---------------------------------------------------------------- the library

def library_page(lang):
    book = LIBRARY[lang]
    last = len(book) - 1
    parts = [("part_start", range(0, 4)), ("part_screens", range(4, 18)), ("part_reference", range(18, last + 1))]
    groups = [(t(key, lang), [(book[i]["id"], "", cap(book[i]["label"])) for i in rows]) for key, rows in parts]
    panes = []
    for i, ch in enumerate(book):
        near = lambda k: (book[k]["id"], cap(book[k]["label"])) if 0 <= k <= last else None
        if i == last:
            inside = "".join(f'<h3>{inline(q)}</h3>' + "".join(f"<p>{inline(a)}</p>" for a in answer) for q, answer in questions(lang))
        else:
            inside = blocks_html(ch["blocks"], lang)
        kicker = f'<p class="lede">{esc(cap(ch["kicker"]))}</p>' if ch["kicker"] else ""
        panes.append(f"""<section class="pane text" id="{ch['id']}" data-pane>
  <h2>{inline(cap(ch['title']))}</h2>{kicker}
  {inside}
  {turn(lang, near(i - 1), near(i + 1))}
</section>""")
    body = f"""<div class="wrap split">
  {side(lang, groups, t('nav_library', lang))}
  <div class="panes" data-panes><h1 class="quiet">{esc(t('library_h1', lang))}</h1>
{chr(10).join(panes)}
  </div>
</div>"""
    here = path("library", lang)
    faq = {"@type": "FAQPage", "@id": C.SITE + here + "#questions", "inLanguage": lang, "mainEntity": [
        {"@type": "Question", "name": plain(q), "acceptedAnswer": {"@type": "Answer", "text": " ".join(plain(a) for a in answer)}}
        for q, answer in questions(lang)]}
    return page(lang, both("library"), t("library_title", lang), t("library_desc", lang), body,
                [org(lang), website(), crumbs(lang, t("nav_library", lang), here), faq], active="library")


# ---------------------------------------------------------------- the comparison

def way(lang, name, w):
    """Where a program sits: your computer, the way in, the server and what is added to it."""
    say = lambda v: pick(v, lang) if isinstance(v, tuple) else v
    there = (f'<span class="put">{esc(say(w["there"]))}</span>' if w["there"] else f'<span class="none">{esc(t("nothing_added", lang))}</span>')
    more = (f'<div class="hop"><span class="line"><i>{esc(w["more"])}</i></span><div class="spot"><small>{esc(t("other_servers", lang))}</small><span class="put">agent</span></div></div>'
            if w.get("more") else "")
    return f"""<div class="way{' own' if name == 'Kubo' else ''}"><h3>{esc(name)}</h3>
  <div class="road"><div class="spot"><small>{esc(t('your_pc', lang))}</small><span class="run">{esc(say(w['here']))}</span></div>
    <span class="line"><i>{esc(w['line'])}</i></span>
    <div class="spot"><small>{esc(t('your_server', lang))}</small>{there}</div></div>{more}
  <p>{esc(say(w['back']))}</p></div>"""


def compare_page(lang):
    chosen = []
    for key in V.ORDER:
        name = V.NAMES[key]
        rows = "".join(f'<tr><th scope="row">{esc(pick(a, lang))}</th><td>{esc(pick(b, lang))}</td><td data-who="{esc(name)}">{esc(pick(c, lang))}</td></tr>' for a, b, c in V.APART[key])
        lists = "".join(f'<div><h3>{esc(title)}</h3><ul class="dash">{"".join(f"<li>{esc(x)}</li>" for x in pick(items, lang))}</ul></div>' for title, items in (
            (t("compare_better", lang).format(x=name), V.BETTER[key]), (t("compare_kubo", lang), V.KUBO_WHEN[key])))
        sources = ", ".join(f'<a href="{u}" target="_blank" rel="noopener nofollow">{esc(re.sub(r"^https://(www[.])?", "", u).rstrip("/"))}</a>' for u in V.SOURCES[key])
        chosen.append(f"""<section class="pane" id="{key}" data-pane>
  <h2>{esc(name)}</h2><p class="lede">{esc(pick(V.LINE[key], lang))}</p>
  <div class="ways-two">{way(lang, 'Kubo', V.KUBO_WAY)}{way(lang, name, V.WAYS[key])}</div>
  <div class="scroll"><table class="apart"><thead><tr><td></td><th scope="col">Kubo</th><th scope="col">{esc(name)}</th></tr></thead><tbody>{rows}</tbody></table></div>
  <div class="cols even">{lists}</div>
  <p class="sources">{esc(t('compare_sources', lang))}{' :' if lang == 'fr' else ':'} {sources}</p>
</section>""")
    pickers = "".join(f'<a href="#{key}" data-pane-link="{key}">{esc(V.NAMES[key])}</a>' for key in V.ORDER)
    head = "".join(f'<th scope="col">{esc(x)}</th>' for x in ["Kubo"] + [V.NAMES[k] for k in V.ORDER])
    nl = set(V.NL)
    cell = lambda v: f'<td{" class=" + chr(34) + "nl" + chr(34) if v in nl else ""}>{esc(v)}</td>'
    table = "".join(f'<tr><th scope="row">{esc(pick(r[0], lang))}</th>' + "".join(cell(pick(v, lang)) for v in r[1:]) + "</tr>" for r in V.TABLE)
    note = esc(t("compare_checked", lang)).replace("{mail}", f'<a href="{C.MAILTO}">{esc(t("compare_mail", lang))}</a>.')
    body = f"""<div class="wrap page">
  <h1>{esc(t('compare_h1', lang))}</h1><p class="lede">{esc(t('compare_lede', lang))}</p>
  <nav class="picker" aria-label="{esc(t('compare_pick', lang))}"><span>{esc(t('compare_pick', lang))}</span>{pickers}</nav>
  <div class="panes" data-panes>{chr(10).join(chosen)}</div>
  <details class="all"><summary>{esc(t('compare_all', lang))}</summary>
    <div class="scroll"><table class="whole"><thead><tr><td></td>{head}</tr></thead><tbody>{table}</tbody></table></div></details>
  <p class="sources">{note}</p>
</div>"""
    return page(lang, both("compare"), t("compare_title", lang), t("compare_desc", lang), body,
                [org(lang), website(), crumbs(lang, t("nav_compare", lang), path("compare", lang))], active="compare")


# ---------------------------------------------------------------- the news

def news_page(lang):
    first, rest = RELEASES[lang][0], RELEASES[lang][1:]
    chip = "" if first["released"] else f' <span class="chip">{esc(t("news_next", lang))}</span>'
    older = "".join(f"""<details class="version" id="{r['id']}"><summary><b>{esc(r['label'])}</b><span>{esc(cap(r['kicker']))}</span><time>{esc(when(r['note'], lang))}</time></summary>
  <div class="text">{blocks_html(r['blocks'], lang, heading='h4')}</div></details>""" for r in rest)
    body = f"""<div class="wrap page news">
  <article class="text" id="{first['id']}"><p class="date">{esc(when(first['note'], lang))}{chip}</p>
    <h1>{esc(first['title'])}</h1><p class="lede">{esc(cap(first['kicker']))}</p>
    {blocks_html(first['blocks'], lang, heading='h2')}</article>
  <section class="before"><h2>{esc(t('news_before', lang))}</h2>{older}</section>
</div>"""
    return page(lang, both("news"), t("news_title", lang), t("news_desc", lang), body,
                [org(lang), website(), software(lang, RELEASES[lang]), crumbs(lang, t("nav_news", lang), path("news", lang))], active="news")


# ---------------------------------------------------------------- the studio

def gemmie_page(lang):
    story = "".join(f"<p>{esc(p)}</p>" for p in pick(C.T["gemmie_story"], lang))
    line = "".join(f'<li><a href="{path("news", lang)}#{r["id"]}"><b>{esc(".".join(r["label"].split(".")[:2]))}</b><time>{esc(when(r["note"], lang))}</time>'
                   f'<span>{esc(cap(r["kicker"]))}</span></a></li>' for r in RELEASES[lang])
    facts = "".join(f"<div><dt>{esc(a)}</dt><dd>{esc(b)}</dd></div>" for a, b in pick(C.T["studio_facts"], lang))
    social = "".join(f'<a href="{u}" target="_blank" rel="noopener"><b>{esc(a)}</b> {esc(b)}</a>' for a, b, u in pick(C.T["social"], lang))
    body = f"""<div class="wrap page story">
  <div class="tale"><h1>{esc(t('gemmie_h1', lang))}</h1>{story}</div>
  <aside><ol class="line-of">{line}</ol></aside>
</div>
<section class="maker"><div class="wrap">
  <div class="studio"><h2>{esc(t('studio_h2', lang))} {g_word()}</h2><dl>{facts}</dl>
    <p class="links">{go(C.STUDIO, t('studio_go', lang), True)}</p>
    <p class="follow">{social}</p></div>
  {ask(lang)}
</div></section>"""
    return page(lang, both("gemmie"), t("gemmie_title", lang), t("gemmie_desc", lang), body,
                [org(lang), website(), {"@type": "AboutPage", "name": t("gemmie_title", lang), "url": C.SITE + path("gemmie", lang),
                                        "about": {"@id": C.SITE + "/#gemmie"}}, crumbs(lang, "Gemmie", path("gemmie", lang))], active="gemmie")


def not_found(lang):
    body = f"""<div class="wrap page lost"><p class="date">404</p><h1>{esc(t('nf_h1', lang))}</h1><p class="lede">{esc(t('nf_p', lang))}</p>
  <p class="links">{go(path('home', lang), t('home', lang))}{go(path('screens', lang), t('nav_screens', lang))}</p></div>"""
    return page(lang, {"en": "/404.html", "fr": "/fr/404.html"}, t("nf_title", lang), t("description", lang), body,
                [org(lang)], robots="noindex", home=False)


# ---------------------------------------------------------------- what machines read

def feed(lang):
    path = "/" if lang == "en" else "/fr/"
    news = "/news.html" if lang == "en" else "/fr/news.html"
    out = [r for r in RELEASES[lang] if r["released"]]

    def stamp(note):
        parts = note.split("-") + ["01"] * (3 - len(note.split("-")))
        return f"{parts[0]}-{parts[1]}-{parts[2]}T12:00:00Z"

    entries = []
    for r in out:
        body = blocks_html([b for b in r["blocks"] if b[0] not in ("title", "kicker", "picture")], lang, frames=False)
        entries.append(f"""  <entry>
    <id>tag:kubo.gemmi-e.com,2026:{lang}:{r['label']}</id>
    <title>{esc(r['title'])}: {esc(r['kicker'])}</title>
    <link href="{C.SITE}{news}#{r['id']}"/>
    <updated>{stamp(r['note'])}</updated>
    <content type="html">{esc(body)}</content>
  </entry>""")
    return f"""<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xml:lang="{lang}">
  <id>{C.SITE}{path}</id>
  <title>Kubo</title>
  <subtitle>{esc(t('news_lede', lang))}</subtitle>
  <link href="{C.SITE}{path}"/>
  <link rel="self" href="{C.SITE}{path}feed.xml"/>
  <updated>{stamp(out[0]['note'])}</updated>
  <author><name>Gemmie</name><uri>{C.STUDIO}</uri></author>
  <icon>{C.SITE}/assets/icons/android-chrome-192x192.png</icon>
{chr(10).join(entries)}
</feed>
"""


def sitemap():
    pages = [("/", "/fr/", 1.0, C.STAGE), ("/screens.html", "/fr/screens.html", 0.9, [s["id"] for s in C.SCREENS]),
             ("/compare.html", "/fr/compare.html", 0.8, []), ("/learn.html", "/fr/learn.html", 0.8, []),
             ("/news.html", "/fr/news.html", 0.7, []), ("/gemmie.html", "/fr/gemmie.html", 0.5, [])]
    urls = []
    for en, fr, prio, pictures in pages:
        for here, lang in ((en, "en"), (fr, "fr")):
            images = ""
            if pictures:
                seen = []
                for name in [s[0] for sid in pictures for s in SCREEN[sid]["shots"][:1 if prio == 1.0 else None]]:
                    p = pic(name, lang)["abs"]
                    if p not in seen:
                        seen.append(p)
                images = "".join(f"\n    <image:image><image:loc>{p}</image:loc></image:image>" for p in seen)
            urls.append(f"""  <url>
    <loc>{C.SITE}{here}</loc>
    <lastmod>{TODAY}</lastmod>
    <priority>{prio if lang == 'en' else round(prio - 0.1, 1)}</priority>
    <xhtml:link rel="alternate" hreflang="en" href="{C.SITE}{en}"/>
    <xhtml:link rel="alternate" hreflang="fr" href="{C.SITE}{fr}"/>
    <xhtml:link rel="alternate" hreflang="x-default" href="{C.SITE}{en}"/>{images}
  </url>""")
    return ('<?xml version="1.0" encoding="UTF-8"?>\n'
            '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" '
            'xmlns:xhtml="http://www.w3.org/1999/xhtml" '
            'xmlns:image="http://www.google.com/schemas/sitemap-image/1.1">\n' + "\n".join(urls) + "\n</urlset>\n")


ROBOTS = f"""# kubo.gemmi-e.com
User-agent: *
Allow: /
# Downloads are counted when they are opened; crawlers would only add noise to the counts.
Disallow: /download/
Disallow: /api/
Disallow: /_stats/

Sitemap: {C.SITE}/sitemap.xml
"""


def md_blocks(blocks):
    out = []
    for kind, value in blocks:
        if kind in ("title", "kicker"):
            continue
        if kind == "heading":
            out.append(f"\n### {value}\n")
        elif kind == "p":
            out.append(value + "\n")
        elif kind == "items":
            out.extend(f"- {v}" for v in value)
            out.append("")
        elif kind == "statuss":
            out.extend(f"- [{s}] {x}" for s, x in value)
            out.append("")
        elif kind == "codes":
            out.append("```\n" + "\n".join(value) + "\n```\n")
        elif kind == "rows":
            out.extend(f"- {row[0]}: {' | '.join(row[1:])}" for row in value)
            out.append("")
        elif kind == "picture":
            out.append(f"![{value[0]}]({pic(value[1], 'en')['abs']})\n")
    return "\n".join(out)


def llms():
    lang = "en"
    lines = [
        "# Kubo", "",
        f"> {t('hero_lede', lang)} Nothing is installed on the server and nothing is sent to a cloud. "
        "Free desktop app for Windows, macOS and Linux, in English and French. Made by Gemmie, a digital "
        "architecture studio run by one developer in Kigali.", "",
        "Kubo is not the IPFS implementation of the same name.", "",
        f"- Version: {VERSION}",
        "- Platforms: Windows 10 and 11 (installer, portable zip), macOS (Apple Silicon, Intel), Linux (.deb, .rpm, .tar.gz)",
        "- Servers: Debian, Ubuntu, Raspberry Pi OS, RHEL, Rocky, Alma, Fedora, Arch, openSUSE, over SSH",
        "- Price: free, no account; source published, proprietary licence",
        f"- Contact: {C.EMAIL}; studio: {C.STUDIO}", "",
        "## Pages", "",
        f"- [Home]({C.SITE}/): what Kubo is, six screens, download",
        f"- [Screens]({C.SITE}/screens.html): every screen, what it shows, what can be changed there, the commands it sends",
        f"- [Comparison]({C.SITE}/compare.html): Kubo beside Cockpit, Webmin, Portainer, MobaXterm and Termius, with sources",
        f"- [Why Kubo exists]({C.SITE}/gemmie.html): its author, and how it started",
        f"- [Library]({C.SITE}/learn.html): how Kubo reads a server, what it keeps and how it is sealed, root and safety, every screen, every flaw it flags, limits",
        f"- [What's new]({C.SITE}/news.html): every version, newest first",
        f"- [Version française]({C.SITE}/fr/): the same site in French",
        f"- [Download]({C.RELEASES}): every package with its SHA-256", "",
        "## Screens", "",
    ]
    for sc in C.SCREENS:
        lines.append(f"- [{pick(sc['name'], 'en')}]({C.SITE}/screens.html#{sc['id']}): {pick(sc['line'], 'en')}")
    lines += ["", "## Gemmie", "",
              f"- [Studio]({C.STUDIO}): web and mobile apps, e-commerce, APIs, Linux servers, AI integration, technical audits",
              f"- [Reddit]({C.REDDIT})", f"- [YouTube]({C.YOUTUBE})", f"- [GitHub]({C.GITHUB})", "",
              "## Optional", "", f"- [Full text]({C.SITE}/llms-full.txt): the library and every release note, in one file", ""]
    short = "\n".join(lines)

    full = [short.split("## Optional")[0].rstrip(), "", "---", "", "# Library", ""]
    for ch in LIBRARY["en"]:
        full.append(f"## {plain(ch['title'])}\n")
        if ch["kicker"]:
            full.append(f"_{ch['kicker']}_\n")
        full.append(md_blocks(ch["blocks"]))
    full += ["---", "", "# Release notes", ""]
    for r in RELEASES["en"]:
        state = "" if r["released"] else " (next version)"
        full.append(f"## {r['title']}{state}, {when(r['note'], 'en')}\n")
        full.append(f"_{r['kicker']}_\n")
        full.append(md_blocks(r["blocks"]))
    full += ["---", "", "# Screens in detail", ""]
    for sc in C.SCREENS:
        full.append(f"## {pick(sc['name'], 'en')}\n")
        full.append(pick(sc["line"], "en") + "\n")
        full.extend(f"- {x}" for x in sc["does"][0])
        full.append("")
    full += ["---", "", "# Kubo and other programs, facts read on their official pages in December 2026", ""]
    for key in V.ORDER:
        full.append(f"## {V.NAMES[key]}\n")
        full.append(V.LINE[key][0] + "\n")
        full.extend(f"- {a[0]}: Kubo: {b[0]}; {V.NAMES[key]}: {c[0]}" for a, b, c in V.APART[key])
        full.extend(f"- Choose {V.NAMES[key]} when {x}" for x in V.BETTER[key][0])
        full.append("")
    return short, "\n".join(full).replace("\n\n\n", "\n\n")


MANIFEST = {
    "name": "Kubo", "short_name": "Kubo",
    "description": C.T["description"][0],
    "start_url": "/", "scope": "/", "display": "browser",
    "background_color": "#ffffff", "theme_color": "#ffffff",
    "icons": [{"src": "/assets/icons/android-chrome-192x192.png", "sizes": "192x192", "type": "image/png"},
              {"src": "/assets/icons/android-chrome-512x512.png", "sizes": "512x512", "type": "image/png"}],
}


# ---------------------------------------------------------------- writing it all

def write(rel, text):
    path = OUT / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8", newline="\n")
    return path


def check_copy(text, where):
    """The site's own rule: no long dash, no spaced hyphen, in the words people read."""
    visible = re.sub(r"<script.*?</script>|<style.*?</style>|<code.*?</code>|<pre.*?</pre>"
                     r"|<li class=\"(?:out|run)\">.*?</li>", " ", text, flags=re.S)
    visible = re.sub(r"<[^>]+>", " ", visible)
    for bad in ("—", "–", " - "):
        if bad in visible:
            i = visible.index(bad)
            raise SystemExit(f"{where}: '{bad}' in: …{visible[max(0, i - 50):i + 50]}…")


LIBRARY, RELEASES = {}, {}


def main():
    if not (SHOTS / "network.webp").exists():
        raise SystemExit("no pictures yet: run site/shots.py first")
    for lang in LANGS:
        LIBRARY[lang] = read_book("library", lang)
        for ch in LIBRARY[lang]:
            ch["id"] = slug(ch["label"])
        RELEASES[lang] = releases_of(lang)
    if len(LIBRARY["en"]) != len(LIBRARY["fr"]):
        raise SystemExit("the English and French libraries do not have the same chapters")

    ASSETS.mkdir(parents=True, exist_ok=True)
    for name in ("site.css", "site.js"):
        shutil.copyfile(HERE / "static" / name, ASSETS / name)
    moved = json.dumps({"screens": C.MOVED, "chapters": C.CHAPTERS_MOVED}, separators=(",", ":"))
    script = (ASSETS / "site.js").read_text(encoding="utf-8")
    (ASSETS / "site.js").write_text(script.replace("{/* moved */}", moved), encoding="utf-8", newline="\n")
    shutil.copytree(HERE / "static" / "fonts", ASSETS / "fonts", dirs_exist_ok=True)
    icons = ROOT / "assets"
    (ASSETS / "icons").mkdir(parents=True, exist_ok=True)
    for name in ("android-chrome-192x192.png", "android-chrome-512x512.png", "apple-touch-icon.png",
                 "favicon-16x16.png", "favicon-32x32.png"):
        shutil.copyfile(icons / name, ASSETS / "icons" / name)
    shutil.copyfile(icons / "kubo.ico", OUT / "favicon.ico")

    written = []
    for lang in LANGS:
        prefix = "" if lang == "en" else "fr/"
        for rel, build in (("index.html", home), ("screens.html", screens_page), ("learn.html", library_page),
                           ("compare.html", compare_page), ("news.html", news_page), ("gemmie.html", gemmie_page),
                           ("404.html", not_found)):
            text = build(lang)
            check_copy(text, prefix + rel)
            written.append(write(prefix + rel, text))
        written.append(write(prefix + "feed.xml", feed(lang)))
    written.append(write("sitemap.xml", sitemap()))
    written.append(write("robots.txt", ROBOTS))
    short, full = llms()
    written.append(write("llms.txt", short))
    written.append(write("llms-full.txt", full))
    written.append(write("site.webmanifest", json.dumps(MANIFEST, indent=2) + "\n"))
    for path in written:
        print(f"{path.relative_to(ROOT).as_posix():28} {path.stat().st_size // 1024:4} KB")


if __name__ == "__main__":
    main()
