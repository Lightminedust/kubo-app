# -*- coding: utf-8 -*-
"""Builds kubo.gemmi-e.com into annexes/, the folder that is copied as it is to the web server.

    python site/build.py

Reads the words from site/content.py, the release notes and the library from the app's own books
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

def badge(state, lang):
    return f'<span class="b">[<i>{C.BADGE[lang][state]}</i>]</span>'


def status(state, text, lang, tag="li"):
    return f'<{tag} class="st {state}">{badge(state, lang)}<span>{inline(text)}</span></{tag}>'


def g_mark(size=22):
    return f'<span class="g" style="--s:{size}px" aria-hidden="true">G<i>/</i></span>'


def g_word():
    return '<span class="gw">GEMMIE<i>/</i></span>'


def head_row(word, n, total=8):
    return (f'<div class="head"><span class="word">{esc(word)}</span><span class="rule"></span>'
            f'<span class="n">{n:02d} / {total:02d}</span></div>')


def blocks_html(blocks, lang, skip=("title", "kicker"), heading="h3", frames=True):
    out = []
    for kind, value in blocks:
        if kind in skip:
            continue
        if kind == "heading":
            out.append(f"<{heading}>{inline(value)}</{heading}>")
        elif kind == "p":
            out.append(f"<p>{inline(value)}</p>")
        elif kind == "items":
            out.append('<ul class="dash">' + "".join(f"<li>{inline(v)}</li>" for v in value) + "</ul>")
        elif kind == "statuss":
            out.append("<ul>" + "".join(status(s, x, lang) for s, x in value) + "</ul>")
        elif kind == "codes":
            out.append('<pre class="cmds">' + "\n".join(f"<span>$</span> {esc(v)}" for v in value) + "</pre>")
        elif kind == "rows":
            out.append('<table class="rows"><tbody>' + "".join(
                "<tr>" + "".join(f"<td>{inline(c)}</td>" for c in row) + "</tr>" for row in value) + "</tbody></table>")
        elif kind == "picture":
            cap, name = value
            if frames:
                out.append(f'<figure class="frame">{img(name, lang, cap)}<figcaption>{esc(cap)}</figcaption></figure>')
        elif kind == "rule":
            out.append("<hr>")
    return "\n".join(out)


# ---------------------------------------------------------------- the page around everything

def asset_url(name):
    data = (ASSETS / name).read_bytes()
    return f"/assets/{name}?v={hashlib.sha1(data).hexdigest()[:10]}"


def page(lang, paths, title, desc, body, graph, og_image=None, robots="index, follow, max-image-preview:large",
         home=True, active=None):
    here = paths[lang]
    other = "fr" if lang == "en" else "en"
    canonical = C.SITE + here
    og_image = og_image or (C.SITE + ("/assets/social.png" if lang == "en" else "/assets/social-fr.png"))
    alt = {"en": paths["en"], "fr": paths["fr"]}
    redirect = (
        "(function(){var h=document.documentElement.lang,a=" + json.dumps(alt) + ","
        "q=/[?&]lang=(en|fr)\\b/.exec(location.search),w=q&&q[1],s=null,k=1;"
        "try{s=localStorage.getItem('kubo-lang');if(w)localStorage.setItem('kubo-lang',w);}catch(e){k=0;}"
        "if(!w&&k)w=s||(h==='en'&&/^fr\\b/i.test(navigator.language||'')?'fr':null);"
        "if(w&&w!==h)location.replace(a[w]+location.hash);})();"
    ) if home else ""
    ld = json.dumps({"@context": "https://schema.org", "@graph": graph}, ensure_ascii=False, indent=1).replace("</", "<\\/")
    hreflang = "" if not home else (
        f'<link rel="alternate" hreflang="en" href="{C.SITE}{paths["en"]}">\n'
        f'<link rel="alternate" hreflang="fr" href="{C.SITE}{paths["fr"]}">\n'
        f'<link rel="alternate" hreflang="x-default" href="{C.SITE}{paths["en"]}">\n')
    feed = "/feed.xml" if lang == "en" else "/fr/feed.xml"
    root = "/" if lang == "en" else "/fr/"
    library = "/learn.html" if lang == "en" else "/fr/learn.html"
    news = "/news.html" if lang == "en" else "/fr/news.html"

    def nav_link(href, key, cls="", me=None):
        current = ' aria-current="page"' if me and me == active else ""
        klass = f' class="{cls}"' if cls else ""
        return f'<a{klass} href="{href}"{current}>{esc(t(key, lang))}</a>'

    langs = "".join(
        f'<a href="{paths[code]}" hreflang="{code}" lang="{code}" data-lang-to="{code}"'
        f'{" aria-current=" + chr(34) + "true" + chr(34) if code == lang else ""}>{code}</a>' for code in LANGS)
    bar = f"""<a class="skip" href="#main">{esc(t('skip', lang))}</a>
<header class="bar"><div class="wrap">
  <a class="wordmark" href="{root}" aria-label="Kubo">kubo<i>_</i></a>
  <a class="by" href="{root}#gemmie"><span>{esc(t('by', lang))}</span>{g_mark(20)}{g_word()}</a>
  <nav class="nav" aria-label="Kubo">
    {nav_link(news if active in ('news', 'library') else root + '#news', 'nav_news', me='news')}
    {nav_link(root + '#screens', 'nav_screens')}
    {nav_link(library, 'nav_library', me='library')}
    {nav_link(root + '#gemmie', 'nav_gemmie', 'opt')}
    <span class="langs">{langs}</span>
  </nav>
  <a class="btn small" href="#download">{esc(t('nav_download', lang))}</a>
  <button class="menu" type="button" aria-expanded="false">{esc(t('menu', lang))}</button>
</div></header>"""

    def foot_link(href, text, outside=False):
        rel = ' target="_blank" rel="noopener"' if outside else ""
        return f'<li><a href="{href}"{rel}>{esc(text)}</a></li>'

    footer = f"""<footer><div class="wrap">
  <div class="foot-grid">
    <div class="foot-brand">
      <div class="row"><a class="wordmark" href="{root}" aria-label="Kubo">kubo<i>_</i></a><span>{esc(t('foot_product', lang))}</span></div>
      <a class="row" href="{C.STUDIO}" target="_blank" rel="noopener">{g_mark(30)}{g_word()}</a>
      <p>{esc(t('foot_ip', lang))}</p>
    </div>
    <div><h4>{esc(t('foot_kubo', lang))}</h4><ul>
      {foot_link(news, t('nav_news', lang))}
      {foot_link(root + '#screens', t('nav_screens', lang))}
      {foot_link(library, t('nav_library', lang))}
      {foot_link('#download', t('nav_download', lang))}
      {foot_link(library + '#questions', t('faq_h2', lang).lower())}
    </ul></div>
    <div><h4>{esc(t('foot_gemmie', lang))}</h4><ul>
      {foot_link(C.STUDIO, 'gemmi-e.com', True)}
      {foot_link(C.REDDIT, 'r/Gemmie', True)}
      {foot_link(C.YOUTUBE, 'youtube @gemmie_a', True)}
      {foot_link('mailto:' + C.EMAIL + '?subject=Kubo', C.EMAIL)}
    </ul></div>
    <div><h4>{esc(t('foot_code', lang))}</h4><ul>
      {foot_link(C.SOURCE, t('foot_source', lang), True)}
      {foot_link(C.RELEASES, t('foot_releases', lang), True)}
      {foot_link(C.ISSUES, t('foot_issues', lang), True)}
      {foot_link(feed, t('foot_feed', lang))}
      {foot_link('/llms.txt', 'llms.txt')}
    </ul></div>
  </div>
  <div class="foot-legal"><span>{esc(t('foot_counter', lang))}</span><span>{esc(t('foot_ipfs', lang))}</span></div>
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
{hreflang}<meta name="theme-color" content="#08080d">
<meta name="color-scheme" content="dark">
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
<link rel="stylesheet" href="{asset_url('site.css')}">
{'<script>' + redirect + '</script>' if redirect else ''}
<script type="application/ld+json">
{ld}
</script>
<script src="{asset_url('site.js')}" defer></script>
</head>
<body>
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
    shots = ["network", "users", "docker", "servers", "health", "editor-script-deploy-run"]
    return {
        "@type": "SoftwareApplication", "@id": C.SITE + "/#kubo", "name": "Kubo",
        "description": t("description", lang), "url": C.SITE + ("/" if lang == "en" else "/fr/"),
        "applicationCategory": "DeveloperApplication",
        "applicationSubCategory": pick(("Linux server management", "Administration de serveurs Linux"), lang),
        "operatingSystem": "Windows 10, Windows 11, macOS, Linux",
        "softwareVersion": VERSION, "datePublished": first,
        "dateModified": out[0]["note"] if out else first,
        "releaseNotes": C.SITE + ("/news.html" if lang == "en" else "/fr/news.html"),
        "downloadUrl": C.RELEASES, "installUrl": C.SITE + ("/#download" if lang == "en" else "/fr/#download"),
        "softwareRequirements": pick(("An SSH account on a Linux server", "Un compte SSH sur un serveur Linux"), lang),
        "isAccessibleForFree": True, "inLanguage": ["en", "fr"],
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "USD",
                   "availability": "https://schema.org/InStock"},
        "image": C.SITE + ("/assets/social.png" if lang == "en" else "/assets/social-fr.png"),
        "screenshot": [{"@type": "ImageObject", "url": pic(s, lang)["abs"],
                        "caption": next((pick((c[1], c[2]), lang) for sc in C.SCOPES for c in sc["shots"] if c[0] == s), "")}
                       for s in shots],
        "featureList": [pick(sc["line"], lang) for sc in C.SCOPES],
        "author": {"@id": C.SITE + "/#gemmie"}, "publisher": {"@id": C.SITE + "/#gemmie"},
        "sameAs": [C.GITHUB, C.SOURCE],
    }


def crumbs(lang, name, path):
    root = C.SITE + ("/" if lang == "en" else "/fr/")
    return {"@type": "BreadcrumbList", "itemListElement": [
        {"@type": "ListItem", "position": 1, "name": "Kubo", "item": root},
        {"@type": "ListItem", "position": 2, "name": name, "item": C.SITE + path}]}


# ---------------------------------------------------------------- the home page

def releases_of(lang):
    out = []
    for ch in read_book("news", lang):
        released = vtuple(ch["label"]) <= vtuple(VERSION)
        out.append({**ch, "released": released, "id": "v" + ch["label"].replace(".", "-")})
    return out


def weave(lang):
    w = pick(C.T["weave"], lang)
    tones = ["#35e8ff", "#35e8ff", "#b58cff", "#ffb347", "#ffb347", "#f0f0f5"]
    parts = ['<svg class="weave" viewBox="0 0 600 340" role="img" aria-label="' + esc(t("promise_h2", lang)) + '">']
    cy = 180
    for i, (name, tone) in enumerate(zip(w["items"], tones)):
        y = 22 + i * 56
        parts.append(f'<path class="lit" stroke="{tone}" stroke-opacity=".55" d="M160 {y + 16} C 215 {y + 16}, 215 {cy}, 262 {cy}"/>')
        parts.append(f'<rect class="box" x="10" y="{y}" width="150" height="32"/>')
        parts.append(f'<rect x="20" y="{y + 12}" width="8" height="8" fill="{tone}"/>')
        parts.append(f'<text class="lbl" x="38" y="{y + 21}">{esc(name)}</text>')
    parts.append(f'<rect class="core" x="262" y="{cy - 22}" width="104" height="44"/>')
    parts.append(f'<text class="core-t" x="278" y="{cy + 5}">kubo_</text>')
    parts.append(f'<path class="lit" stroke="#ff2d55" d="M366 {cy} C 396 {cy}, 396 110, 420 110"/>')
    parts.append(f'<path class="lit" stroke="#5f6174" stroke-dasharray="3 4" d="M366 {cy} C 396 {cy}, 396 250, 420 250"/>')
    parts.append('<rect class="box" x="420" y="92" width="150" height="36" style="stroke:#ff2d55"/>')
    parts.append(f'<text class="lbl" x="434" y="115">{esc(w["reading"])}</text>')
    parts.append('<rect class="box" x="420" y="232" width="150" height="36"/>')
    parts.append(f'<text class="lbl" x="434" y="255">$ {esc(w["shell"])}</text>')
    parts.append(f'<text x="420" y="292">{esc(w["dig"])}</text>')
    parts.append("</svg>")
    return "".join(parts)


def scope_data(scope, lang):
    shots = "".join(
        f'<li data-shot data-src="{pic(n, lang)["src"]}" data-full="{pic(n, lang)["src"]}" '
        f'data-thumb="{pic(n, lang)["thumb"]}" data-cap="{esc(pick((en, fr), lang))}" '
        f'data-w="{pic(n, lang)["w"]}" data-h="{pic(n, lang)["h"]}"></li>'
        for n, en, fr in scope["shots"])
    paras = "".join(f"<p>{inline(p)}</p>" for p in pick(scope["text"], lang))
    flags = "".join(status(s, pick((en, fr), lang), lang) for s, en, fr in scope["flags"])
    lines = []
    for line in scope["demo"]:
        kind = line[0]
        if kind == "cmd":
            lines.append(f'<li class="run">{esc(line[1])}</li>')
        elif kind == "out":
            lines.append(f'<li class="out">{esc(line[1])}</li>')
        else:
            lines.append(f'<li class="{kind}">{badge(kind, lang)}<span>{esc(pick((line[1], line[2]), lang))}</span></li>')
    chips = "".join(f'<span class="chip">{esc(x)}</span>' for x in scope["tech"])
    more = ""
    if scope["lib"] is not None:
        chapter = LIBRARY[lang][scope["lib"]]
        href = ("/learn.html#" if lang == "en" else "/fr/learn.html#") + chapter["id"]
        more = f'<p><a class="act" href="{href}">{esc(t("sheet_more", lang))}</a></p>'
    return f"""<div class="scope-data" id="d-{scope['id']}" hidden>
<ul>{shots}</ul>
<div class="d-text">
<div><h3>{esc(t('sheet_says', lang))}</h3>{paras}</div>
<div><h3>{esc(t('sheet_demo', lang))}</h3><div class="term"><div class="term-bar"><b>kubo_</b><span>alex@web-01 · {esc(t('sample', lang))}</span></div><ol>{''.join(lines)}</ol></div></div>
<div><h3>{esc(t('sheet_flags', lang))}</h3><ul>{flags}</ul></div>
<div><h3>{esc(t('sheet_tech', lang))}</h3><div class="chips">{chips}</div></div>
{more}
</div>
</div>"""


def scope_card(scope, lang):
    first = scope["shots"][0]
    chip = ""
    if scope.get("new"):
        chip = f'<span class="chip tone">{esc(t("new_chip", lang))}</span>'
    elif scope.get("chip"):
        chip = f'<span class="chip tone">{esc(pick(scope["chip"], lang))}</span>'
    chips = "".join(f'<span class="chip">{esc(x)}</span>' for x in scope["tech"][:4])
    wide = " wide" if scope.get("wide") else ""
    flagged = ""
    if scope.get("wide"):
        flagged = '<div class="flagged">' + "".join(
            status(s, pick((en, fr), lang), lang, "div") for s, en, fr in scope["flags"][:2]) + "</div>"
    library = "/learn.html" if lang == "en" else "/fr/learn.html"
    return f"""<a class="scope t-{scope['tone']}{wide}" href="{library}#screen-{scope['id']}" data-scope="{scope['id']}" data-word="{esc(pick(scope['word'], lang))}">
  <div class="pic">{img(first[0], lang, pick((first[1], first[2]), lang), thumb=True)}{chip}</div>
  <div class="in"><h3>{esc(pick(scope['name'], lang))}</h3><p>{esc(pick(scope['line'], lang))}</p>{flagged}
  <div class="chips">{chips}</div><span class="open">{esc(t('open', lang))}</span></div>
</a>"""


def questions(lang):
    book = LIBRARY_RAW[lang][-1]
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


def download_dialog(lang):
    """The one way to download, on every page: the system first, then the file, then what to do with it."""
    fr = lang == "fr"
    mb = (lambda x: x.replace(".", ",") + " Mo") if fr else (lambda x: x + " MB")
    dl = t("get", lang)
    counted = ("exe", "zip", "msi", "macarm", "macintel", "deb", "rpm", "targz")

    def get(kind_label, title, key, lead, href, size_text):
        cls = "btn" if lead else "act"
        return (f'<div class="get{" lead" if lead else ""}"><span class="n">{esc(kind_label)}</span><h4>{esc(title)}</h4>'
                f'<div class="foot"><a class="{cls}" href="{href}" data-explain="{key}">{esc(dl)}</a>'
                f'<span data-size="{key}">{size_text}</span>'
                f'{f"<span class=count data-count={key} hidden></span>" if key in counted else ""}</div></div>')

    def system(key, name, sub):
        return (f'<button type="button" class="sys" role="tab" id="tab-{key}" data-tab="{key}" aria-controls="pane-{key}" '
                f'aria-selected="false"><b>{name}</b><span>{esc(t(sub, lang))}</span>'
                f'<span class="here" hidden>{esc(t("this_pc", lang))}</span></button>')

    return f"""<dialog class="getbox t-red" id="download" aria-labelledby="get-title">
  <div class="sheet-head"><span class="word">kubo</span><h2 id="get-title" data-version>v{VERSION}</h2>
    <span class="count">{esc(t('get_free', lang))}</span>
    <span class="total" data-dl-total hidden><b data-dl-total-n></b> {esc(t('dl_total', lang))}</span>
    <button class="x" type="button" aria-label="{esc(t('sheet_close', lang))}">×</button></div>
  <div class="get-body">
    <p class="step"><b>1</b>{esc(t('step_system', lang))}</p>
    <div class="systems" role="tablist">
      {system('win', 'windows', 'sys_win')}
      {system('mac', 'macos', 'sys_mac')}
      {system('linux', 'linux', 'sys_linux')}
    </div>
    <div class="files">
      <p class="step"><b>2</b>{esc(t('step_file', lang))}</p>
      <div class="pane" id="pane-win" role="tabpanel" aria-labelledby="tab-win" hidden>
        <div class="gets">
          {get(t('installer', lang), 'Kubo-Setup.exe', 'exe', True, '/download/Kubo-Setup.exe', mb('81.6'))}
          {get(t('portable', lang), 'Kubo-windows-portable.zip', 'zip', False, '/download/Kubo-windows-portable.zip', mb('79.9'))}
          {get(t('msi', lang), 'Kubo.msi', 'msi', False, C.MSI, mb('81.0'))}
          <div class="get" data-winget-card hidden><span class="n">winget</span>
            <div class="cmd"><code data-winget-command>winget install Gemmie.Kubo</code><button type="button" data-copy="[data-winget-command]" data-explain="winget">{esc(t('copy', lang))}</button></div></div>
        </div>
        <p class="note">{t('win_note', lang)}</p>
      </div>
      <div class="pane" id="pane-mac" role="tabpanel" aria-labelledby="tab-mac" hidden>
        <div class="gets">
          {get('apple silicon · M1 M2 M3 M4', 'Kubo-macos-aarch64.dmg', 'macarm', True, C.MAC_ARM, mb('83.2'))}
          {get('intel', 'Kubo-macos-x86_64.dmg', 'macintel', False, C.MAC_INTEL, mb('84.9'))}
        </div>
        <p class="note">{t('mac_note', lang)}</p>
      </div>
      <div class="pane" id="pane-linux" role="tabpanel" aria-labelledby="tab-linux" hidden>
        <div class="gets">
          {get('debian · ubuntu', '.deb', 'deb', True, '/download/kubo_amd64.deb', mb('62.8'))}
          {get('fedora · rhel · opensuse', '.rpm', 'rpm', False, '/download/kubo.x86_64.rpm', mb('62.9'))}
          {get(t('any_distro', lang), '.tar.gz', 'targz', False, '/download/Kubo-linux-x86_64.tar.gz', mb('81.9'))}
        </div>
        <p class="note">{t('linux_note', lang)}</p>
      </div>
    </div>
    <div class="after" hidden>
      <p class="step"><b>3</b>{esc(t('step_then', lang))}</p>
      <div class="install"><span class="kind"></span><h3></h3><p class="started">{esc(t('started', lang))} · <span class="size"></span></p><ol></ol></div>
      <button class="act" type="button" data-back>{esc(t('other_files', lang))}</button>
    </div>
  </div>
  <div class="sheet-foot"><a class="act" href="{C.RELEASES}" target="_blank" rel="noopener">{esc(t('dl_other', lang))}</a></div>
</dialog>"""


def library_links(lang):
    """Four doors into the library, so the home page stays short."""
    library = "/learn.html" if lang == "en" else "/fr/learn.html"
    picks = [(0, "t-cyan"), (1, "t-green"), (14, "t-red"), (16, "t-amber")]
    tiles = []
    for i, tone in picks:
        ch = LIBRARY[lang][i]
        tiles.append(f'<a class="door {tone}" href="{library}#{ch["id"]}"><span class="n">{esc(ch["label"])}</span>'
                     f'<h3>{inline(ch["title"])}</h3><span class="open">{esc(t("read", lang))}</span></a>')
    return f"""<section id="library" class="t-violet"><div class="wrap">
  {head_row(t('lib_word', lang), 4, 5)}
  <h2 class="title">{esc(t('lib_h2', lang))}</h2>
  <p class="lead">{esc(t('lib_line', lang))}</p>
  <div class="doors">{''.join(tiles)}</div>
  <div class="all"><a class="act" href="{library}">{esc(t('lib_open', lang))}</a></div>
</div></section>"""


def home(lang):
    rel = RELEASES[lang]
    feat = rel[0]
    root = "/" if lang == "en" else "/fr/"
    news_page = "/news.html" if lang == "en" else "/fr/news.html"

    # ---- hero
    checks = "".join(status(s, x, lang, "div") for s, x in pick(C.T["hero_checks"], lang))
    facts = "".join(f"<span>{esc(f)}</span>" for f in pick(C.T["facts"], lang)) + f'<span data-version>v{VERSION}</span>'
    fresh = "t-green" if feat["released"] else "t-amber"
    fresh_word = t("latest_new", lang) if feat["released"] else t("latest_next", lang)
    hero = f"""<section class="hero" id="top"><div class="wrap">
  <div class="hero-top">
    <div>
      <p class="kicker">{esc(t('hero_kicker', lang))}</p>
      <h1>{esc(t('hero_h1', lang))}</h1>
      <p class="lede">{esc(t('hero_lede', lang))}</p>
      <div class="cta">
        <a class="btn" href="#download">{esc(t('get_kubo', lang))}</a>
        <a class="btn ghost" href="#screens">{esc(t('see_screens', lang))}</a>
      </div>
      <div class="facts">{facts}</div>
    </div>
    <div>
      <a class="latest {fresh}" href="#news">
        <div class="top"><span class="word">{esc(fresh_word)}</span><time class="grey" datetime="{feat['note']}">{esc(when(feat['note'], lang))}</time></div>
        <strong>kubo {esc(feat['label'])}</strong>
        <p>{esc(feat['kicker'])}</p>
        <span class="go">{esc(t('latest_go', lang))}</span>
      </a>
      <div class="checks">{checks}</div>
    </div>
  </div>
  <figure class="frame">
    <div class="frame-bar"><b>kubo_</b><span>{esc(t('hero_bar', lang))}</span><span class="sp"><i></i><i></i><i></i></span></div>
    {img('network', lang, t('hero_cap', lang), lazy=False)}
    <figcaption>{esc(t('hero_cap', lang))}</figcaption>
  </figure>
</div></section>"""

    # ---- what's new: the latest version only; the others are one link away
    text_blocks = [b for b in feat["blocks"] if b[0] not in ("title", "kicker", "picture")]
    pics = feat["pictures"]
    thumbs = "".join(
        f'<button type="button" data-src="{pic(f, lang)["src"]}" data-full="{pic(f, lang)["src"]}" '
        f'data-cap="{esc(c)}" data-w="{pic(f, lang)["w"]}" data-h="{pic(f, lang)["h"]}" '
        f'aria-label="{esc(c)}" aria-current="{"true" if i == 0 else "false"}">'
        f'<img src="{pic(f, lang)["thumb"]}" alt="" width="{pic(f, lang)["tw"]}" height="{pic(f, lang)["th"]}" loading="lazy" decoding="async"></button>'
        for i, (c, f) in enumerate(pics))
    gallery = ""
    if pics:
        c0, f0 = pics[0]
        gallery = f"""<div class="release-gallery" data-gallery>
        <figure class="frame main">{img(f0, lang, c0)}<figcaption class="cap">{esc(c0)}</figcaption></figure>
        <div class="thumbs">{thumbs}</div></div>"""
    state = t("news_out", lang) if feat["released"] else t("news_next", lang)
    news = f"""<section id="news" class="t-green"><div class="wrap">
  {head_row(t('news_word', lang), 1, 5)}
  <h2 class="title">{esc(t('news_h2', lang))}</h2>
  <article class="release t-green">
    <div class="release-head"><span class="word">{esc(feat['label'])}</span><h3>Kubo {esc(feat['label'])}</h3>
      <span class="tag">{esc(feat['kicker'])}</span>
      <span class="date"><span class="chip tone {'t-green' if feat['released'] else 't-amber'}">{esc(state)}</span> <time datetime="{feat['note']}">{esc(when(feat['note'], lang))}</time></span></div>
    <div class="release-body">
      <div class="release-text">{blocks_html(text_blocks, lang, heading='h4', frames=False)}</div>
      {gallery}
    </div>
  </article>
  <div class="all"><a class="act" href="{news_page}">{esc(t('news_all', lang))}</a></div>
</div></section>"""

    # ---- the promise
    promise = f"""<section id="promise" class="promise t-red"><div class="wrap">
  {head_row(t('promise_word', lang), 2, 5)}
  <h2 class="title">{esc(t('promise_h2', lang))}</h2>
  <div class="promise-grid">
    <blockquote><p>{esc(t('promise', lang))}</p></blockquote>
    {weave(lang)}
  </div>
</div></section>"""

    # ---- screens
    groups, gtabs = [], []
    for i, (key, name) in enumerate(C.GROUPS):
        members = [s for s in C.SCOPES if s["group"] == key]
        groups.append(f'<div class="group" id="g-{key}" data-group="{key}" role="tabpanel" aria-labelledby="gt-{key}">'
                      f'<h3 class="group-name">{esc(pick(name, lang))}</h3>'
                      f'<div class="grid">{"".join(scope_card(s, lang) for s in members)}</div></div>')
        gtabs.append(f'<button type="button" role="tab" id="gt-{key}" data-group-tab="{key}" aria-controls="g-{key}" '
                     f'aria-selected="{"true" if i == 0 else "false"}">{esc(pick(name, lang))}<span>{len(members)}</span></button>')
    data = "\n".join(scope_data(s, lang) for s in C.SCOPES)
    screens = f"""<section id="screens"><div class="wrap">
  {head_row(t('screens_word', lang), 3, 5)}
  <h2 class="title">{esc(t('screens_h2', lang))}</h2>
  <div class="group-tabs" role="tablist" hidden>{''.join(gtabs)}</div>
  {''.join(groups)}
</div>
{data}
</section>"""

    # ---- gemmie
    facts_rows = "".join(f"<tr><td>{esc(a)}</td><td>{esc(b)}</td></tr>" for a, b in pick(C.T["gemmie_facts"], lang))
    socials = "".join(
        f'<a class="social {tone}" href="{href}"{" target=" + chr(34) + "_blank" + chr(34) + " rel=" + chr(34) + "noopener" + chr(34) if href.startswith("http") else ""}>'
        f'<span class="ic">{esc(ic)}</span><span><b>{esc(name)}</b><span>{esc(what)}</span></span></a>'
        for ic, name, what, href, tone in pick(C.T["social"], lang))
    gemmie = f"""<section id="gemmie" class="gemmie t-red"><div class="wrap">
  {head_row(t('gemmie_word', lang), 5, 5)}
  <div class="gem-grid">
    <div>
      <div class="lockup">{g_mark(64)}{g_word()}</div>
      <h2 class="motto">{esc(t('gemmie_motto', lang))}</h2>
      <p class="lead">{esc(t('gemmie_p', lang))}</p>
      <div class="cta">
        <a class="btn" href="{C.STUDIO}" target="_blank" rel="noopener">{esc(t('gemmie_start', lang))}</a>
        <a class="btn ghost" href="{C.STUDIO}" target="_blank" rel="noopener">gemmi-e.com/contact</a>
      </div>
      <div class="socials">{socials}</div>
    </div>
    <div>
      <div class="panel t-red"><h3>gemmie/</h3><table class="rows"><tbody>{facts_rows}</tbody></table></div>
      <div class="panel t-amber" style="margin-top:16px"><h3>{esc(t('support_h3', lang))}</h3><p>{esc(t('support_p', lang))}</p>
        <div class="cmd" style="margin-top:14px"><code id="share-link">{C.SITE}{'/' if lang == 'en' else '/fr/'}</code><button type="button" data-copy="#share-link">{esc(t('copy', lang))}</button></div>
      </div>
    </div>
  </div>
</div></section>"""

    dialogs = f"""<dialog class="sheet" id="sheet" aria-labelledby="sheet-title">
  <div class="sheet-head"><span class="word"></span><h2 id="sheet-title"></h2><span class="count"></span>
    <button class="x" type="button" aria-label="{esc(t('sheet_close', lang))}">×</button></div>
  <div class="sheet-body">
    <div class="sheet-pics"><div class="main"><img alt="" data-full=""></div><p class="cap"></p><div class="thumbs"></div></div>
    <div class="sheet-text"></div>
  </div>
  <div class="sheet-foot"><button class="act" type="button" data-prev></button><span class="grow"></span><button class="act" type="button" data-next></button></div>
</dialog>"""

    body = "\n".join([hero, news, promise, screens, library_links(lang), gemmie, dialogs])
    graph = [org(lang), website(), software(lang, rel),
             {"@type": "WebPage", "@id": C.SITE + root + "#page", "url": C.SITE + root, "name": t("title", lang),
              "description": t("description", lang), "inLanguage": lang, "isPartOf": {"@id": C.SITE + "/#website"},
              "about": {"@id": C.SITE + "/#kubo"}, "primaryImageOfPage": pic("network", lang)["abs"],
              "dateModified": TODAY}]
    return page(lang, {"en": "/", "fr": "/fr/"}, t("title", lang), t("description", lang), body, graph, active="home")


# ---------------------------------------------------------------- the library and the news

def scope_full(scope, lang):
    """A screen in full, in the library: every picture, what it does, what it flags, what it sends, and the
    chapter of the book that goes further."""
    shots = scope["shots"]
    n0, en0, fr0 = shots[0]
    thumbs = "".join(
        f'<button type="button" data-src="{pic(n, lang)["src"]}" data-full="{pic(n, lang)["src"]}" '
        f'data-cap="{esc(pick((en, fr), lang))}" data-w="{pic(n, lang)["w"]}" data-h="{pic(n, lang)["h"]}" '
        f'aria-label="{esc(pick((en, fr), lang))}" aria-current="{"true" if i == 0 else "false"}">'
        f'<img src="{pic(n, lang)["thumb"]}" alt="" width="{pic(n, lang)["tw"]}" height="{pic(n, lang)["th"]}" loading="lazy" decoding="async"></button>'
        for i, (n, en, fr) in enumerate(shots)) if len(shots) > 1 else ""
    paras = "".join(f"<p>{inline(p)}</p>" for p in pick(scope["text"], lang))
    flags = "".join(status(s, pick((en, fr), lang), lang) for s, en, fr in scope["flags"])
    lines = []
    for line in scope["demo"]:
        if line[0] == "cmd":
            lines.append(f'<li class="run">{esc(line[1])}</li>')
        elif line[0] == "out":
            lines.append(f'<li class="out">{esc(line[1])}</li>')
        else:
            lines.append(f'<li class="{line[0]}">{badge(line[0], lang)}<span>{esc(pick((line[1], line[2]), lang))}</span></li>')
    chips = "".join(f'<span class="chip">{esc(x)}</span>' for x in scope["tech"])
    chip = ""
    if scope.get("new"):
        chip = f'<span class="chip tone">{esc(t("new_chip", lang))}</span>'
    elif scope.get("chip"):
        chip = f'<span class="chip tone">{esc(pick(scope["chip"], lang))}</span>'
    return f"""<article class="chapter screen t-{scope['tone']}" id="screen-{scope['id']}">
  <div class="label"><span class="word">{esc(pick(scope['word'], lang))}</span>{chip}</div>
  <h2>{esc(pick(scope['name'], lang))}</h2><p class="k">{esc(pick(scope['line'], lang))}</p>
  <div class="screen-grid">
    <div class="release-gallery" data-gallery>
      <figure class="frame main">{img(n0, lang, pick((en0, fr0), lang))}<figcaption class="cap">{esc(pick((en0, fr0), lang))}</figcaption></figure>
      {f'<div class="thumbs">{thumbs}</div>' if thumbs else ''}
    </div>
    <div class="screen-text">
      <h3>{esc(t('sheet_says', lang))}</h3>{paras}
      <h3>{esc(t('sheet_flags', lang))}</h3><ul>{flags}</ul>
      <h3>{esc(t('sheet_tech', lang))}</h3><div class="chips">{chips}</div>
    </div>
  </div>
  <h3>{esc(t('sheet_demo', lang))}</h3>
  <div class="term"><div class="term-bar"><b>kubo_</b><span>alex@web-01 · {esc(t('sample', lang))}</span></div><ol>{''.join(lines)}</ol></div>
</article>"""


def library_page(lang):
    chapters = LIBRARY[lang]
    raw = LIBRARY_RAW[lang]
    path = "/learn.html" if lang == "en" else "/fr/learn.html"
    root = "/" if lang == "en" else "/fr/"
    news = "/news.html" if lang == "en" else "/fr/news.html"
    by_scope = {}
    for sc in C.SCOPES:
        if sc["lib"] is not None:
            by_scope.setdefault(sc["lib"], sc["id"])

    def chapter(ch, extra=""):
        kicker = f'<p class="k">{esc(ch["kicker"])}</p>' if ch["kicker"] else ""
        return f"""<article class="chapter prose t-red" id="{ch['id']}">
  <div class="label"><span class="word">{esc(ch['label'])}</span></div>
  <h2>{inline(ch['title'])}</h2>{kicker}
  {blocks_html(ch['blocks'], lang)}{extra}
</article>"""

    # ---- start: how it reads, what it keeps, root
    sealed = (f'<div class="panel t-violet" style="margin-top:20px"><h3>{esc(t("sealed_h3", lang))}</h3>'
              + "".join(f'<p>{esc(p)}</p>' for p in pick(C.T["sealed"], lang)) + "</div>")
    start = [chapter(chapters[0]), chapter(chapters[1], sealed),
             chapter(chapters[2]), chapter(chapters[3])]

    # ---- every screen, each followed by its chapter of the book when it has one of its own
    screens = []
    for key, name in C.GROUPS:
        screens.append(f'<h2 class="part-sub">{esc(pick(name, lang))}</h2>')
        for sc in (s for s in C.SCOPES if s["group"] == key):
            block = scope_full(sc, lang)
            if sc["lib"] is not None and by_scope.get(sc["lib"]) == sc["id"] and sc["lib"] not in (2, 13):
                ch = chapters[sc["lib"]]
                deep = (f'<div class="deep prose" id="{ch["id"]}"><p class="n">{esc(t("in_depth", lang))}</p>'
                        f'<h3 class="deep-title">{inline(ch["title"])}</h3>{blocks_html(ch["blocks"], lang)}</div>')
                block = block.replace("\n</article>", "\n" + deep + "\n</article>")
            screens.append(block)
    screens.append(chapter(chapters[13]))

    # ---- reference: the flaws, the limits, the questions, the versions
    flaws = raw[14]
    panels, current = [], None
    for kind, value in flaws["blocks"]:
        if kind == "heading":
            current = [value, []]
            panels.append(current)
        elif kind == "statuss" and current:
            current[1].extend(value)
    lead = next((v for k, v in flaws["blocks"] if k == "p"), "")
    flag_html = "".join(
        f'<div class="panel t-red"><h3>{esc(h)}</h3><ul>{"".join(status(s, x, lang) for s, x in lines)}</ul></div>'
        for h, lines in panels)
    flaws_html = f"""<article class="chapter prose t-red" id="{chapters[14]['id']}">
  <div class="label"><span class="word">{esc(flaws['label'])}</span></div>
  <h2>{esc(flaws['title'])}</h2>
  <p>{inline(lead)}</p>
  <div class="flags two">{flag_html}</div>
</article>"""
    qs = questions(lang)
    faq_html = "".join(
        f"<details><summary><h3>{esc(q)}</h3></summary>"
        f"<div>{''.join(f'<p>{inline(a)}</p>' for a in ans)}</div></details>"
        for q, ans in qs)
    faq = f"""<article class="chapter t-red" id="questions">
  <div class="label"><span class="word">{esc(chapters[16]['label'])}</span></div>
  <h2>{esc(t('faq_h2', lang))}</h2>
  <div class="faq" style="margin-top:18px">{faq_html}</div>
</article>"""
    versions = "".join(
        f'<a class="ver {"t-green" if r["released"] else "t-amber"}" href="{news}#{r["id"]}">'
        f'<span class="word">{esc(r["label"])}</span><span class="kick">{esc(r["kicker"])}</span>'
        f'<time datetime="{r["note"]}">{esc(when(r["note"], lang))}</time></a>'
        for r in RELEASES[lang])
    versions_html = f"""<article class="chapter t-green" id="versions">
  <div class="label"><span class="word">{esc(t('nav_news', lang))}</span></div>
  <h2>{esc(t('versions_h2', lang))}</h2><p class="k">{esc(t('versions_k', lang))}</p>
  <div class="vers">{versions}</div>
</article>"""
    reference = [flaws_html, chapter(chapters[15]), faq, versions_html]

    # ---- the margin
    def toc_link(href, text, new=False):
        return f'<a href="#{href}"{" class=" + chr(34) + "new" + chr(34) if new else ""}>{esc(text)}</a>'
    toc = (f'<p class="toc-h">{esc(t("part_start", lang))}</p>'
           + "".join(toc_link(ch["id"], ch["label"]) for ch in chapters[:4])
           + f'<p class="toc-h">{esc(t("part_screens", lang))}</p>'
           + "".join(toc_link("screen-" + s["id"], pick(s["name"], lang), s.get("new")) for s in C.SCOPES)
           + toc_link(chapters[13]["id"], chapters[13]["label"])
           + f'<p class="toc-h">{esc(t("part_reference", lang))}</p>'
           + toc_link(chapters[14]["id"], chapters[14]["label"]) + toc_link(chapters[15]["id"], chapters[15]["label"])
           + toc_link("questions", chapters[16]["label"]) + toc_link("versions", t("versions_h2", lang).lower()))

    def part(key, n, inner, intro=""):
        return f'<div class="part" id="part-{key}">{head_row(t("part_" + key, lang), n, 3)}{intro}{"".join(inner)}</div>'

    body = f"""<div class="page-head"><div class="wrap">
  <p class="crumbs"><a href="{root}">kubo</a> / {esc(t('nav_library', lang))}</p>
  <h1>{esc(t('library_h1', lang))}</h1>
  <p class="lead">{esc(t('library_lede', lang))}</p>
  <div class="cta" style="margin-top:22px"><a class="btn" href="#download">{esc(t('get_kubo', lang))}</a>
    <a class="btn ghost" href="#part-screens">{esc(t('part_screens', lang))}</a></div>
</div></div>
<div class="wrap book">
  <nav class="toc" aria-label="{esc(t('contents', lang))}">{toc}</nav>
  <div>
    {part('start', 1, start)}
    {part('screens', 2, screens, f'<p class="lead part-lead">{esc(t("screens_intro", lang))}</p>')}
    {part('reference', 3, reference)}
  </div>
</div>"""
    graph = [org(lang), website(),
             {"@type": "TechArticle", "@id": C.SITE + path + "#article", "headline": t("library_title", lang),
              "description": t("library_desc", lang), "inLanguage": lang, "url": C.SITE + path,
              "image": pic("scope-full", lang)["abs"], "dateModified": TODAY,
              "author": {"@id": C.SITE + "/#gemmie"}, "publisher": {"@id": C.SITE + "/#gemmie"},
              "about": {"@id": C.SITE + "/#kubo"}, "isPartOf": {"@id": C.SITE + "/#website"}},
             {"@type": "FAQPage", "@id": C.SITE + path + "#questions", "inLanguage": lang, "mainEntity": [
                 {"@type": "Question", "name": q,
                  "acceptedAnswer": {"@type": "Answer", "text": " ".join(plain(a) for a in ans)}} for q, ans in qs]},
             crumbs(lang, t("library_h1", lang), path)]
    return page(lang, {"en": "/learn.html", "fr": "/fr/learn.html"}, t("library_title", lang),
                t("library_desc", lang), body, graph, active="library")


def news_page(lang):
    rel = RELEASES[lang]
    path = "/news.html" if lang == "en" else "/fr/news.html"
    root = "/" if lang == "en" else "/fr/"
    toc = "".join(f'<a href="#{r["id"]}"{" class=" + chr(34) + "new" + chr(34) if not r["released"] else ""}>{esc(r["label"])}</a>' for r in rel)
    parts = []
    for r in rel:
        state = t("news_out", lang) if r["released"] else t("news_next", lang)
        tone = "t-green" if r["released"] else "t-amber"
        parts.append(f"""<article class="chapter prose" id="{r['id']}">
  <div class="label"><span class="word {tone}">{esc(r['label'])}</span><span class="note"><time datetime="{r['note']}">{esc(when(r['note'], lang))}</time>{'' if r['released'] else ' · ' + esc(state)}</span></div>
  <h2>{esc(r['title'])}</h2><p class="k">{esc(r['kicker'])}</p>
  {blocks_html(r['blocks'], lang)}
</article>""")
    body = f"""<div class="page-head"><div class="wrap">
  <p class="crumbs"><a href="{root}">kubo</a> / {esc(t('nav_news', lang))}</p>
  <h1>{esc(pick(('What is new in Kubo', 'Nouveautés de Kubo'), lang))}</h1>
  <p class="lead">{esc(t('news_lede', lang))}</p>
</div></div>
<div class="wrap book">
  <nav class="toc" aria-label="{esc(t('contents', lang))}">{toc}</nav>
  <div>{''.join(parts)}</div>
</div>"""
    graph = [org(lang), website(),
             {"@type": "CollectionPage", "@id": C.SITE + path + "#page", "name": t("news_title", lang),
              "description": t("news_desc", lang), "inLanguage": lang, "url": C.SITE + path,
              "about": {"@id": C.SITE + "/#kubo"}, "isPartOf": {"@id": C.SITE + "/#website"}, "dateModified": TODAY},
             crumbs(lang, t("nav_news", lang), path)]
    return page(lang, {"en": "/news.html", "fr": "/fr/news.html"}, t("news_title", lang), t("news_desc", lang),
                body, graph, active="news")


def not_found(lang):
    root = "/" if lang == "en" else "/fr/"
    lines = "".join(status(s, x, lang, "div") for s, x in pick(C.T["nf_lines"], lang))
    body = f"""<section class="hero"><div class="wrap">
  <p class="kicker">404</p><h1>{esc(t('nf_h1', lang))}</h1><div class="checks">{lines}</div>
  <div class="cta"><a class="btn" href="{root}">{esc(t('home', lang))}</a><a class="btn ghost" href="{root}#screens">{esc(t('see_screens', lang))}</a></div>
</div></section>"""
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
    pages = [("/", "/fr/", 1.0, True), ("/learn.html", "/fr/learn.html", 0.8, False), ("/news.html", "/fr/news.html", 0.7, False)]
    urls = []
    for en, fr, prio, pictures in pages:
        for here, lang in ((en, "en"), (fr, "fr")):
            images = ""
            if pictures:
                seen = []
                for name in ["network"] + [s[0] for sc in C.SCOPES for s in sc["shots"]]:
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
        f"- [Home]({C.SITE}/): what Kubo is, the latest update, every screen, privacy, download, questions",
        f"- [Library]({C.SITE}/learn.html): how Kubo reads a server, what it keeps and how it is sealed, root and safety, every screen, every flaw it flags, limits",
        f"- [What's new]({C.SITE}/news.html): every version, newest first",
        f"- [Version française]({C.SITE}/fr/): the same site in French",
        f"- [Download]({C.RELEASES}): every package with its SHA-256", "",
        "## Screens", "",
    ]
    for sc in C.SCOPES:
        lines.append(f"- {pick(sc['name'], 'en')}: {pick(sc['line'], 'en')} With: {', '.join(sc['tech'])}.")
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
    for sc in C.SCOPES:
        full.append(f"## {pick(sc['name'], 'en')}\n")
        full.extend(p + "\n" for p in sc["text"][0])
        full.extend(f"- [{s}] {en}" for s, en, fr in sc["flags"])
        full.append("")
    return short, "\n".join(full).replace("\n\n\n", "\n\n")


MANIFEST = {
    "name": "Kubo", "short_name": "Kubo",
    "description": C.T["description"][0],
    "start_url": "/", "scope": "/", "display": "browser",
    "background_color": "#08080d", "theme_color": "#08080d",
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


LIBRARY_RAW, LIBRARY, RELEASES = {}, {}, {}


def main():
    if not (SHOTS / "network.webp").exists():
        raise SystemExit("no pictures yet: run site/shots.py first")
    for lang in LANGS:
        LIBRARY_RAW[lang] = read_book("library", lang)
        for ch in LIBRARY_RAW[lang]:
            ch["id"] = slug(ch["label"])
        LIBRARY[lang] = LIBRARY_RAW[lang]
        RELEASES[lang] = releases_of(lang)
    if len(LIBRARY["en"]) != len(LIBRARY["fr"]):
        raise SystemExit("the English and French libraries do not have the same chapters")

    ASSETS.mkdir(parents=True, exist_ok=True)
    for name in ("site.css", "site.js"):
        shutil.copyfile(HERE / "static" / name, ASSETS / name)
    icons = ROOT / "assets"
    (ASSETS / "icons").mkdir(parents=True, exist_ok=True)
    for name in ("android-chrome-192x192.png", "android-chrome-512x512.png", "apple-touch-icon.png",
                 "favicon-16x16.png", "favicon-32x32.png"):
        shutil.copyfile(icons / name, ASSETS / "icons" / name)
    shutil.copyfile(icons / "kubo.ico", OUT / "favicon.ico")

    written = []
    for lang in LANGS:
        prefix = "" if lang == "en" else "fr/"
        for rel, build in (("index.html", home), ("learn.html", library_page), ("news.html", news_page),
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
