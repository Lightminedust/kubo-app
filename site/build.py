# -*- coding: utf-8 -*-
"""Builds kubo.gemmi-e.com into annexes/, the folder that is copied as it is to the web server.

    python site/build.py

content.py and compare.py hold the words, base.py what every page is made with, pages.py what each page holds,
static/ the look and the script. The release notes and the library are read from the app's own books
(app/src/main/resources/com/kubo/library), the version from gradle.properties, the pictures are made by
shots.py. English pages at the root, French ones in fr/, and what search engines and language models read:
sitemap.xml, robots.txt, llms.txt, llms-full.txt, feed.xml.
"""
import datetime
import hashlib
import json
import posixpath
import re
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import compare as V  # noqa: E402
import content as C  # noqa: E402
import pages  # noqa: E402
from base import (ASSETS, HERE, LANGS, LIBRARY, MARK, OUT, PATHS, RELEASES, ROOT, SHOTS, VERSION, blocks_html, esc,  # noqa: E402
                  outside, path, pic, pick, plain, questions, t, when)

TODAY = datetime.date.today().isoformat()
SCREEN = {s["id"]: s for s in C.SCREENS}
# Words the site must never show, one by line, in a file git leaves aside.
PRIVATE = (HERE / "private-words.txt").read_text(encoding="utf-8").split() if (HERE / "private-words.txt").exists() else []
FONTS = ("geist.woff2", "geist-OFL.txt", "jetbrains-mono.woff2", "jetbrains-mono-OFL.txt")


def both(key):
    return {lang: path(key, lang) for lang in LANGS}


def asset_url(name):
    return f"/assets/{name}?v={hashlib.sha1((ASSETS / name).read_bytes()).hexdigest()[:10]}"


def revision():
    """Changes with the look or the structure of the pages: a browser that kept a former page asks for the new one."""
    files = [ASSETS / "site.css", ASSETS / "site.js", HERE / "pages.py", HERE / "base.py", HERE / "content.py"]
    return hashlib.sha1(b"".join(f.read_bytes() for f in files)).hexdigest()[:8]


# ---------------------------------------------------------------- the page around everything

def page(lang, paths, title, desc, body, graph, active=None, found=True):
    here = paths[lang]
    canonical = C.SITE + here
    og_image = C.SITE + ("/assets/social.png" if lang == "en" else "/assets/social-fr.png")

    def local(url):
        """From this page: the site also opens from a folder, without a server."""
        if not found or url.startswith("/download/"):  # 404.html is served from any address
            return url
        route, sep, fragment = url.partition("#")
        if posixpath.basename(route) in PATHS.values() and route[-1] != "/":
            url = route + "?v=" + REVISION + sep + fragment
        elif route.endswith("/"):
            url = route + "index.html" + sep + fragment
        return posixpath.relpath(url, posixpath.dirname(here))

    # the language kept, or the browser's the first time
    first = "document.documentElement.classList.add('js');"
    if found:
        first += (
            "(function(){var h=document.documentElement.lang,a=" + json.dumps({code: local(url) for code, url in paths.items()}) + ","
            "q=/[?&]lang=(en|fr)\\b/.exec(location.search),w=q&&q[1],s=null,k=1;"
            "try{s=localStorage.getItem('kubo-lang');if(w)localStorage.setItem('kubo-lang',w);}catch(e){k=0;}"
            "if(!w&&k&&location.protocol!=='file:')w=s||(h==='en'&&/^fr\\b/i.test(navigator.language||'')?'fr':null);"
            "if(w&&w!==h)location.replace(a[w]+location.hash);})();")
    ld = json.dumps({"@context": "https://schema.org", "@graph": graph}, ensure_ascii=False, indent=1).replace("</", "<\\/")
    hreflang = "" if not found else "".join(
        f'<link rel="alternate" hreflang="{code}" href="{C.SITE}{paths[to]}">\n' for code, to in (("en", "en"), ("fr", "fr"), ("x-default", "en")))
    root = path("home", lang)
    now = ' aria-current="page"'
    nav = "".join(f'<a href="{path(key, lang)}"{now if key == active else ""}>{esc(t("nav_" + key, lang))}</a>'
                  for key in ("screens", "library", "compare", "news", "gemmie"))
    langs = "".join(f'<a href="{paths[code]}" hreflang="{code}" lang="{code}" data-lang="{code}"{" aria-current=" + chr(34) + "true" + chr(34) if code == lang else ""}>{code.upper()}</a>'
                    for code in LANGS)
    get = "#download" if active == "home" else root + "#download"
    foot = "".join(f'<a href="{href}"{outside(href)}>{esc(text)}</a>' for href, text in (
        (C.GITHUB, "GitHub"), (C.SOURCE, t("foot_source", lang)), (C.RELEASES, t("foot_releases", lang)),
        (C.ISSUES, t("foot_issues", lang)), (path("library", lang) + "#questions", t("questions", lang)),
        (C.REDDIT, "Reddit"), (C.YOUTUBE, "YouTube"), (root + "feed.xml", t("foot_feed", lang))))

    markup = f"""<!DOCTYPE html>
<html lang="{lang}" data-version="{VERSION}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{esc(title)}</title>
<meta name="description" content="{esc(desc)}">
<meta name="robots" content="{'index, follow, max-image-preview:large' if found else 'noindex'}">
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
<link rel="alternate" type="application/atom+xml" title="Kubo" href="{root}feed.xml">
<link rel="preload" href="/assets/fonts/geist.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="{asset_url('site.css')}">
<script>{first}</script>
<script type="application/ld+json">
{ld}
</script>
<script src="{asset_url('site.js')}" defer onerror="document.documentElement.classList.remove('js')"></script>
</head>
<body data-page="{active or ''}">
<a class="skip" href="#main">{esc(t('skip', lang))}</a>
<header class="bar"><div class="wrap">
  <a class="mark" href="{root}" aria-label="Kubo">{MARK}<span>Kubo</span></a>
  <nav class="nav" id="nav" aria-label="Kubo">{nav}</nav>
  <div class="langs">{langs}</div>
  <a class="btn small" href="{get}">{esc(t('nav_download', lang))}</a>
  <button class="menu" type="button" aria-expanded="false" aria-controls="nav" aria-label="{esc(t('menu', lang))}"><i></i><i></i></button>
</div></header>
<main id="main">
{body}
</main>
<footer><div class="wrap">
  <nav aria-label="Gemmie">{foot}</nav>
  <p>{esc(t('foot_ip', lang))}</p>
  <p>{esc(t('foot_counter', lang))}</p>
</div></footer>
<dialog class="zoom" id="zoom"><button class="x" type="button" data-close aria-label="{esc(t('close', lang))}">×</button><div><img alt=""></div></dialog>
</body>
</html>
"""
    markup = re.sub(r'((?:href|src)=")(/[^"]*)"', lambda m: m[1] + local(m[2]) + '"', markup)
    return french(markup) if lang == "fr" else markup


def french(markup):
    """A colon, a question mark or a closing quote never starts a line, nor does the unit of a size."""
    def words(piece):
        if piece.startswith("<"):
            return piece
        piece = re.sub(r" (?=[:;?!»%])|(?<=«) ", "\u00a0", piece)
        return re.sub(r"(?<=\d) (?=(?:Go|Mo|Ko|h|px)\b)", "\u00a0", piece)

    return "".join(words(p) for p in re.split(r"(<script.*?</script>|<pre.*?</pre>|<code.*?</code>|<[^>]+>)", markup, flags=re.S))


# ---------------------------------------------------------------- structured data

def org(lang):
    return {
        "@type": "Organization", "@id": C.SITE + "/#gemmie", "name": "Gemmie", "alternateName": "GEMMIE/", "url": C.STUDIO,
        "logo": {"@type": "ImageObject", "url": C.SITE + "/assets/gemmie.png", "width": 512, "height": 512},
        "description": t("gemmie_desc", lang), "sameAs": [C.REDDIT, C.YOUTUBE, C.GITHUB],
    }


def website():
    return {"@type": "WebSite", "@id": C.SITE + "/#website", "url": C.SITE + "/", "name": "Kubo",
            "inLanguage": ["en", "fr"], "publisher": {"@id": C.SITE + "/#gemmie"}}


def software(lang):
    released = [r for r in RELEASES[lang] if r["released"]]
    return {
        "@type": "SoftwareApplication", "@id": C.SITE + "/#kubo", "name": "Kubo",
        "description": t("description", lang), "url": C.SITE + path("home", lang),
        "applicationCategory": "DeveloperApplication",
        "applicationSubCategory": pick(("Linux server management", "Administration de serveurs Linux"), lang),
        "operatingSystem": "Windows 10, Windows 11, macOS, Linux",
        "softwareVersion": VERSION, "datePublished": released[-1]["note"], "dateModified": released[0]["note"],
        "releaseNotes": C.SITE + path("news", lang),
        "downloadUrl": C.RELEASES, "installUrl": C.SITE + path("home", lang) + "#download",
        "softwareRequirements": pick(("An SSH account on a Linux server", "Un compte SSH sur un serveur Linux"), lang),
        "isAccessibleForFree": True, "inLanguage": ["en", "fr"],
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "USD", "availability": "https://schema.org/InStock"},
        "image": C.SITE + ("/assets/social.png" if lang == "en" else "/assets/social-fr.png"),
        "screenshot": [{"@type": "ImageObject", "url": pic(SCREEN[s]["shots"][0][0], lang)["abs"],
                        "caption": pick(SCREEN[s]["shots"][0][1:], lang)} for s in C.STAGE],
        "featureList": [pick(s["line"], lang) for s in C.SCREENS],
        "author": {"@id": C.SITE + "/#gemmie"}, "publisher": {"@id": C.SITE + "/#gemmie"}, "sameAs": [C.GITHUB, C.SOURCE],
    }


def crumbs(lang, key):
    return {"@type": "BreadcrumbList", "itemListElement": [
        {"@type": "ListItem", "position": 1, "name": "Kubo", "item": C.SITE + path("home", lang)},
        {"@type": "ListItem", "position": 2, "name": t("nav_" + key, lang), "item": C.SITE + path(key, lang)}]}


# ---------------------------------------------------------------- the pages

def home(lang):
    return page(lang, both("home"), t("title", lang), t("description", lang), pages.home(lang), [org(lang), website(), software(lang)], "home")


def screens(lang):
    here = path("screens", lang)
    listed = {"@type": "ItemList", "name": t("screens_title", lang), "itemListElement": [
        {"@type": "ListItem", "position": i + 1, "name": pick(s["name"], lang), "description": pick(s["line"], lang),
         "url": C.SITE + here + "#" + s["id"]} for i, s in enumerate(C.SCREENS)]}
    return page(lang, both("screens"), t("screens_title", lang), t("screens_desc", lang).format(n=len(C.SCREENS)), pages.screens(lang),
                [org(lang), website(), crumbs(lang, "screens"), listed], "screens")


def library(lang):
    faq = {"@type": "FAQPage", "@id": C.SITE + path("library", lang) + "#questions", "inLanguage": lang, "mainEntity": [
        {"@type": "Question", "name": plain(q), "acceptedAnswer": {"@type": "Answer", "text": " ".join(plain(a) for a in answer)}}
        for q, answer in questions(lang)]}
    return page(lang, both("library"), t("library_title", lang), t("library_desc", lang), pages.library(lang),
                [org(lang), website(), crumbs(lang, "library"), faq], "library")


def compare(lang):
    return page(lang, both("compare"), t("compare_title", lang), t("compare_desc", lang), pages.compare(lang),
                [org(lang), website(), crumbs(lang, "compare")], "compare")


def news(lang):
    return page(lang, both("news"), t("news_title", lang), t("news_desc", lang), pages.news(lang),
                [org(lang), website(), software(lang), crumbs(lang, "news")], "news")


def gemmie(lang):
    about = {"@type": "AboutPage", "name": t("gemmie_title", lang), "url": C.SITE + path("gemmie", lang), "about": {"@id": C.SITE + "/#gemmie"}}
    return page(lang, both("gemmie"), t("gemmie_title", lang), t("gemmie_desc", lang), pages.gemmie(lang),
                [org(lang), website(), about, crumbs(lang, "gemmie")], "gemmie")


def not_found(lang):
    return page(lang, {"en": "/404.html", "fr": "/fr/404.html"}, t("nf_title", lang), t("description", lang), pages.not_found(lang), [org(lang)], found=False)


# ---------------------------------------------------------------- what machines read

def feed(lang):
    root = path("home", lang)
    out = [r for r in RELEASES[lang] if r["released"]]

    def stamp(note):
        parts = note.split("-") + ["01"] * (3 - len(note.split("-")))
        return f"{parts[0]}-{parts[1]}-{parts[2]}T12:00:00Z"

    entries = "\n".join(f"""  <entry>
    <id>tag:kubo.gemmi-e.com,2026:{lang}:{r['label']}</id>
    <title>{esc(r['title'])}: {esc(r['kicker'])}</title>
    <link href="{C.SITE}{path('news', lang)}#{r['id']}"/>
    <updated>{stamp(r['note'])}</updated>
    <content type="html">{esc(blocks_html(r['blocks'], lang, pictures=False))}</content>
  </entry>""" for r in out)
    return f"""<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xml:lang="{lang}">
  <id>{C.SITE}{root}</id>
  <title>Kubo</title>
  <subtitle>{esc(t('news_lede', lang))}</subtitle>
  <link href="{C.SITE}{root}"/>
  <link rel="self" href="{C.SITE}{root}feed.xml"/>
  <updated>{stamp(out[0]['note'])}</updated>
  <author><name>Gemmie</name><uri>{C.STUDIO}</uri></author>
  <icon>{C.SITE}/assets/icons/android-chrome-192x192.png</icon>
{entries}
</feed>
"""


def sitemap():
    listed = [("home", 1.0, [SCREEN[s]["shots"][:1] for s in C.STAGE]), ("screens", 0.9, [s["shots"] for s in C.SCREENS]),
              ("compare", 0.8, []), ("library", 0.8, []), ("news", 0.7, []), ("gemmie", 0.5, [])]
    urls = []
    for key, weight, shots in listed:
        for lang in LANGS:
            images = "".join(f"\n    <image:image><image:loc>{src}</image:loc></image:image>"
                             for src in dict.fromkeys(pic(one[0], lang)["abs"] for some in shots for one in some))
            links = "".join(f'\n    <xhtml:link rel="alternate" hreflang="{code}" href="{C.SITE}{path(key, to)}"/>'
                            for code, to in (("en", "en"), ("fr", "fr"), ("x-default", "en")))
            urls.append(f"""  <url>
    <loc>{C.SITE}{path(key, lang)}</loc>
    <lastmod>{TODAY}</lastmod>
    <priority>{weight if lang == 'en' else round(weight - 0.1, 1)}</priority>{links}{images}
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
        if kind == "heading":
            out.append(f"\n### {value}\n")
        elif kind == "p":
            out.append(value + "\n")
        elif kind == "items":
            out.extend([f"- {v}" for v in value] + [""])
        elif kind == "statuss":
            out.extend([f"- [{s}] {x}" for s, x in value] + [""])
        elif kind == "codes":
            out.append("```\n" + "\n".join(value) + "\n```\n")
        elif kind == "rows":
            out.extend([f"- {row[0]}: {' | '.join(row[1:])}" for row in value] + [""])
        elif kind == "picture":
            out.append(f"![{value[0]}]({pic(value[1], 'en')['abs']})\n")
    return "\n".join(out)


def llms():
    lines = [
        "# Kubo", "",
        f"> {t('hero_lede', 'en')} Nothing is sent to a cloud. Free desktop app for Windows, macOS and Linux, in English "
        "and French, made by Gemmie, a digital architecture studio.", "",
        "Kubo is not the IPFS implementation of the same name.", "",
        f"- Version: {VERSION}",
        "- Platforms: Windows 10 and 11 (installer, portable zip, msi), macOS (Apple silicon, Intel), Linux (.deb, .rpm, .tar.gz)",
        "- Servers: Debian, Ubuntu, Raspberry Pi OS, RHEL, Rocky, Alma, Fedora, Arch, openSUSE, over SSH",
        "- Price: free, no account; source published, proprietary licence",
        f"- Studio and contact: {C.STUDIO}", "",
        "## Pages", "",
        f"- [Home]({C.SITE}/): what Kubo is, and every download",
        f"- [Screens]({C.SITE}/screens.html): every screen, what it shows, what can be changed there, the programs it calls on the server",
        f"- [Comparison]({C.SITE}/compare.html): Kubo beside Cockpit, Webmin, Portainer, MobaXterm and Termius, with sources",
        f"- [Library]({C.SITE}/learn.html): how Kubo reads a server, what it keeps and how it is sealed, root and safety, every screen, every flaw it flags, limits",
        f"- [What's new]({C.SITE}/news.html): every version, newest first",
        f"- [Gemmie]({C.SITE}/gemmie.html): the studio that makes Kubo",
        f"- [Version française]({C.SITE}/fr/): the same site in French",
        f"- [Every file with its SHA-256]({C.RELEASES})", "",
        "## Screens", "",
    ]
    lines += [f"- [{s['name'][0]}]({C.SITE}/screens.html#{s['id']}): {s['line'][0]}" for s in C.SCREENS]
    lines += ["", "## Gemmie", "",
              f"- [Studio]({C.STUDIO}): web and mobile apps, online shops, APIs, Linux servers, AI integration, technical audits",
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
        full += [f"## {r['title']}{state}, {when(r['note'], 'en')}\n", f"_{r['kicker']}_\n", md_blocks(r["blocks"])]
    full += ["---", "", "# Screens in detail", ""]
    for s in C.SCREENS:
        full += [f"## {s['name'][0]}\n", s["line"][0] + "\n"] + [f"- {x.lstrip('+')}" for x in s["does"][0]] + [""]
    full += ["---", "", "# Kubo and other programs, facts read on their official pages in December 2026", ""]
    for key in V.ORDER:
        full += [f"## {V.NAMES[key]}\n", V.LINE[key][0] + "\n"]
        full += [f"- {a[0]}: Kubo: {b[0]}; {V.NAMES[key]}: {c[0]}" for a, b, c in V.APART[key]]
        full += [f"- Choose {V.NAMES[key]} when {x}" for x in V.BETTER[key][0]] + [""]
    return short, "\n".join(full).replace("\n\n\n", "\n\n")


MANIFEST = {
    "name": "Kubo", "short_name": "Kubo", "description": C.T["description"][0],
    "start_url": "/", "scope": "/", "display": "browser", "background_color": "#ffffff", "theme_color": "#ffffff",
    "icons": [{"src": f"/assets/icons/android-chrome-{n}x{n}.png", "sizes": f"{n}x{n}", "type": "image/png"} for n in (192, 512)],
}


# ---------------------------------------------------------------- writing it all

def write(rel, text):
    file = OUT / rel
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(text, encoding="utf-8", newline="\n")
    return file


def check_copy(text, where):
    """The site's own rules: no long dash, no spaced hyphen, in the words people read; nobody is named."""
    visible = re.sub(r"<script.*?</script>|<code.*?</code>|<pre.*?</pre>", " ", text, flags=re.S)
    visible = re.sub(r"<[^>]+>", " ", visible)
    for bad in ("—", "–", " - "):
        if bad in visible:
            i = visible.index(bad)
            raise SystemExit(f"{where}: '{bad}' in: …{visible[max(0, i - 50):i + 50]}…")
    named = re.search(r"\b(" + "|".join(["mailto:", *map(re.escape, PRIVATE)]) + ")", text, re.I)
    if named:
        raise SystemExit(f"{where}: the site speaks of Gemmie, not of a person: {named[0]}")


def main():
    global REVISION
    if not (SHOTS / "network.webp").exists():
        raise SystemExit("no pictures yet: run site/shots.py first")
    ASSETS.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(HERE / "static" / "site.css", ASSETS / "site.css")
    moved = json.dumps({"screens": C.MOVED, "chapters": C.CHAPTERS_MOVED,
                        "library": {lang: [ch["id"] for ch in LIBRARY[lang]] for lang in LANGS}}, separators=(",", ":"))
    script = (HERE / "static" / "site.js").read_text(encoding="utf-8").replace("{/* moved */}", moved)
    (ASSETS / "site.js").write_text(script, encoding="utf-8", newline="\n")
    REVISION = revision()
    (ASSETS / "fonts").mkdir(exist_ok=True)
    for name in FONTS:
        shutil.copyfile(HERE / "static" / "fonts" / name, ASSETS / "fonts" / name)
    (ASSETS / "icons").mkdir(exist_ok=True)
    for name in ("android-chrome-192x192.png", "android-chrome-512x512.png", "apple-touch-icon.png", "favicon-16x16.png", "favicon-32x32.png"):
        shutil.copyfile(ROOT / "assets" / name, ASSETS / "icons" / name)
    shutil.copyfile(ROOT / "assets" / "kubo.ico", OUT / "favicon.ico")

    written = []
    for lang in LANGS:
        prefix = "" if lang == "en" else "fr/"
        for rel, build in (("index.html", home), ("screens.html", screens), ("learn.html", library), ("compare.html", compare),
                           ("news.html", news), ("gemmie.html", gemmie), ("404.html", not_found)):
            text = re.sub(r"(?m)^[ \t]+\n", "", build(lang))
            check_copy(text, prefix + rel)
            written.append(write(prefix + rel, text))
        written.append(write(prefix + "feed.xml", feed(lang)))
    short, full = llms()
    for rel, text in (("sitemap.xml", sitemap()), ("robots.txt", ROBOTS), ("llms.txt", short), ("llms-full.txt", full),
                      ("site.webmanifest", json.dumps(MANIFEST, indent=2) + "\n")):
        check_copy(text if rel.startswith("llms") else "", rel)
        written.append(write(rel, text))
    for file in written:
        print(f"{file.relative_to(ROOT).as_posix():28} {file.stat().st_size // 1024:4} KB")


if __name__ == "__main__":
    main()
