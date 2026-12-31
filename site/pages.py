# -*- coding: utf-8 -*-
"""What each page holds between the bar and the foot. The words are in content.py, the look in static/site.css."""
import compare as V
import content as C
from base import (CURSOR, DOWN, GEMMIE, LIBRARY, RELEASES, SOON, VERSION, blocks_html, button, cap, ended, esc, go, img,
                  inline, outside, path, pic, pick, questions, shot, soon, t, when)


# ---------------------------------------------------------------- home

def home(lang):
    name, words, _ = C.LOOKS[0]
    looks = "".join(
        f'<li><a href="{pic(n, lang)["src"]}" data-look="{colour}"{" aria-current=" + chr(34) + "true" + chr(34) if n == name else ""}>'
        f'{img(n, lang, "", thumb=True, lazy=False)}<span>{esc(pick(w, lang))}</span></a></li>' for n, w, colour in C.LOOKS)
    first, rest = pick(C.T["say"], lang)
    four = "".join(
        f'<li><a href="{path("screens", lang)}#{screen}"><span class="pic">{img(picture, lang, title)}</span>'
        f'<h2>{esc(title)}</h2><p>{esc(words)}</p></a></li>' for picture, screen, title, words in pick(C.T["four"], lang))
    note = f'<p class="fine">{esc(t("looks_next", lang))}</p>' if SOON else (
        f'<p class="fine"><a href="{path("news", lang)}">{esc(t("looks_now", lang))}</a></p>')
    return f"""<section class="hero wrap">
  <h1>{ended(t('hero_h1', lang))}</h1>
  <p class="lede">{esc(t('hero_lede', lang))}</p>
  <p class="acts">{button('#download', t('nav_download', lang))}{button(C.GITHUB, 'GitHub', True)}</p>
  <p class="fine">{esc(t('facts', lang))}</p>
</section>
<section class="desk wrap" aria-label="{esc(t('looks', lang))}">
  <div class="frame">{img(name, lang, f"Kubo, {pick(words, lang)}", lazy=False)}</div>
  <ul class="looks">{looks}</ul>
  {note}
</section>
<section class="wrap say"><p><b>{esc(first)}</b> {esc(rest)}</p></section>
<section class="wrap">
  <ul class="four">{four}</ul>
  <p class="more">{go(path('screens', lang), t('all_screens', lang).format(n=len(C.SCREENS)))}{go(path('compare', lang), t('to_compare', lang))}</p>
</section>
{download(lang)}
{gemmie_band(lang)}"""


def download(lang):
    """Every file, in the page itself: nothing to open first, and it works without the script."""
    mb = (lambda x: x.replace(".", ",") + " Mo") if lang == "fr" else (lambda x: x + " MB")

    def get(key, label, file, link, size):
        return (f'<li><a href="/download/{link}" data-get="{key}"><b>{esc(label)}</b><code>{esc(file)}</code>'
                f'<span class="size" data-size="{key}">{mb(size)}</span>{DOWN}</a></li>')

    return f"""<section class="get wrap" id="download" aria-labelledby="get-title">
  <header><h2 id="get-title">{ended(t('dl_title', lang))}</h2>
    <p><span data-version>{VERSION}</span><span data-dl-total hidden> · <span data-dl-total-n></span> {esc(t('dl_total', lang))}</span></p></header>
  <div class="systems">
    <div><h3>Windows <small>{esc(t('sys_win', lang))}</small></h3><ul>
      {get('exe', t('installer', lang), 'Kubo-Setup.exe', 'Kubo-Setup.exe', '89.9')}
      {get('zip', t('portable', lang), 'Kubo-windows-portable.zip', 'Kubo-windows-portable.zip', '88.2')}
      {get('msi', t('msi', lang), f'Kubo-{VERSION}.msi', 'Kubo.msi', '89.3')}
      <li class="winget" hidden><code>winget install Gemmie.Kubo</code><button type="button" data-get="winget">{esc(t('copy', lang))}</button></li></ul>
      <p>{t('win_note', lang)}</p></div>
    <div><h3>macOS <small>{esc(t('sys_mac', lang))}</small></h3><ul>
      {get('macarm', 'Apple silicon', 'Kubo-macos-aarch64.dmg', 'Kubo-macos-aarch64.dmg', '91.5')}
      {get('macintel', 'Intel', 'Kubo-macos-x86_64.dmg', 'Kubo-macos-x86_64.dmg', '92.9')}</ul>
      <p>{t('mac_note', lang)}</p></div>
    <div><h3>Linux <small>{esc(t('sys_linux', lang))}</small></h3><ul>
      {get('deb', 'Debian, Ubuntu', f'kubo_{VERSION}_amd64.deb', 'kubo_amd64.deb', '71.0')}
      {get('rpm', 'Fedora, RHEL, openSUSE', f'kubo-{VERSION}-1.x86_64.rpm', 'kubo.x86_64.rpm', '71.1')}
      {get('targz', t('any_distro', lang), 'Kubo-linux-x86_64.tar.gz', 'Kubo-linux-x86_64.tar.gz', '90.2')}</ul>
      <p>{t('linux_note', lang)}</p></div>
  </div>
  <p class="more">{go(C.RELEASES, t('dl_other', lang))}</p>
</section>
<dialog class="after" id="after" aria-labelledby="after-title">
  <button class="x" type="button" data-close aria-label="{esc(t('close', lang))}">×</button>
  <p class="started">{esc(t('started', lang))}</p>
  <h2 id="after-title"></h2>
  <ol></ol>
  <div class="thanks"><p>{esc(t('after_ask', lang))}</p><p class="acts">{button(C.GITHUB, t('ask_star', lang))}{go(C.COMMENT, t('ask_comment', lang))}</p></div>
</dialog>"""


def gemmie_band(lang):
    return f"""<section class="band"><div class="wrap">
  <div><p class="sign">{GEMMIE}<span>Gemmie</span></p><p>{esc(t('gemmie_p', lang))}</p><p>{go(path('gemmie', lang), t('gemmie_go', lang))}</p></div>
  {request(lang)}
</div></section>"""


def request(lang):
    """The three ways to answer: a star, a comment, a word to the studio."""
    return f"""<div><h2>{esc(t('ask_h2', lang))}</h2><p>{esc(t('ask_p', lang))}</p>
    <p class="acts">{button(C.GITHUB, t('ask_star', lang))}{go(C.COMMENT, t('ask_comment', lang))}{go(C.STUDIO, t('ask_write', lang))}</p></div>"""


# ---------------------------------------------------------------- pages with their contents at the side

def index(groups, lang):
    out = []
    for title, entries in groups:
        head = f"<h2>{esc(title)}</h2>" if title else ""
        out.append(f'<div>{head}<ul>' + "".join(f'<li><a href="#{id}">{esc(label)}</a></li>' for id, label in entries) + "</ul></div>")
    return f'<nav class="index" aria-label="{esc(t("on_page", lang))}">{"".join(out)}</nav>'


def with_index(title, lede, groups, body, lang, kind):
    return f"""<div class="wrap top"><h1>{ended(title)}</h1><p class="lede">{esc(lede)}</p></div>
<div class="wrap doc {kind}">
{index(groups, lang)}
<div class="flow">
{body}
</div>
</div>"""


# ---------------------------------------------------------------- the screens

def screens(lang):
    groups = [(pick(name, lang), [(s["id"], pick(s["name"], lang)) for s in C.SCREENS if s["group"] == key]) for key, name in C.GROUPS]
    return with_index(t("screens_h1", lang), t("screens_lede", lang), groups, "\n".join(one_screen(s, lang) for s in C.SCREENS), lang, "screens")


def one_screen(s, lang):
    name, shots = pick(s["name"], lang), s["shots"]
    first = shots[0]
    strip = ""
    if len(shots) > 1:
        strip = '<ul class="strip">' + "".join(
            f'<li><a href="{pic(n, lang)["src"]}" data-w="{pic(n, lang)["w"]}" data-h="{pic(n, lang)["h"]}" aria-label="{esc(pick(alt, lang))}"'
            f'{" aria-current=" + chr(34) + "true" + chr(34) if n == first[0] else ""}>{img(n, lang, "", thumb=True)}</a></li>'
            for n, *alt in shots) + "</ul>"
    does = "".join(f'<li>{esc(line.lstrip("+"))}{soon(lang) if line.startswith("+") else ""}</li>' for line in pick(s["does"], lang))
    aside = []
    if s["calls"]:
        aside.append(f'<h3>{esc(t("calls", lang))}</h3><p class="calls">' + "".join(f"<code>{esc(c)}</code>" for c in s["calls"]) + "</p>")
    if s["lib"] is not None:
        aside.append(f'<p>{go(path("library", lang) + "#" + LIBRARY[lang][s["lib"]]["id"], t("more_library", lang))}</p>')
    side = f'<div class="aside">{"".join(aside)}</div>' if aside else ""
    return f"""<section id="{s['id']}">
  <h2>{esc(name)}{soon(lang) if s['new'] else ''}</h2>
  <p class="line">{esc(pick(s['line'], lang))}</p>
  <div class="gallery">{shot(first[0], lang, pick(first[1:], lang))}{strip}</div>
  <div class="two"><ul class="does">{does}</ul>{side}</div>
</section>"""


# ---------------------------------------------------------------- the library

def library(lang):
    book = LIBRARY[lang]
    cuts = [("part_start", 0, 4), ("part_screens", 4, 18), ("part_reference", 18, len(book))]
    groups = [(t(part, lang), [(ch["id"], cap(ch["label"])) for ch in book[a:b]]) for part, a, b in cuts]
    out = []
    for ch in book[:-1]:
        lede = f'<p class="line">{inline(cap(ch["kicker"]))}</p>' if ch["kicker"] else ""
        out.append(f'<section id="{ch["id"]}"><h2>{inline(cap(ch["title"]))}</h2>{lede}\n{blocks_html(ch["blocks"], lang)}</section>')
    asked = "".join(f"<h3>{inline(cap(q))}</h3>" + "".join(f"<p>{inline(a)}</p>" for a in answer) for q, answer in questions(lang))
    out.append(f'<section id="{book[-1]["id"]}"><h2>{esc(t("questions", lang))}</h2>\n{asked}</section>')
    return with_index(t("library_h1", lang), t("library_lede", lang), groups, "\n".join(out), lang, "book")


# ---------------------------------------------------------------- the news

def news(lang):
    out, entries = [], []
    out_now = [r for r in RELEASES[lang] if r["released"]]
    coming = [r for r in RELEASES[lang] if not r["released"]]
    if SOON and not coming:
        entries.append(("next", cap(t("next_version", lang))))
        out.append(f'<section id="next"><h2>{esc(cap(t("next_version", lang)))}</h2>\n<ul>'
                   + "".join(f"<li>{inline(x)}</li>" for x in pick(C.COMING, lang)) + "</ul></section>")
    for r in coming:
        entries.append((r["id"], r["label"]))
        out.append(f'<section id="{r["id"]}"><h2>{esc(r["label"])}{soon(lang)}</h2><p class="line">{inline(cap(r["kicker"]))}</p>\n{blocks_html(r["blocks"], lang)}</section>')
    for i, r in enumerate(out_now):
        entries.append((r["id"], r["label"]))
        head = f'<h2>{esc(r["label"])}</h2><time datetime="{r["note"]}">{esc(when(r["note"], lang))}</time><p class="line">{inline(cap(r["kicker"]))}</p>'
        body = blocks_html(r["blocks"], lang)
        out.append(f'<section id="{r["id"]}"><header>{head}</header>\n{body}</section>' if i == 0 else
                   f'<details id="{r["id"]}"><summary>{head}</summary>\n{body}</details>')
    return with_index(t("news_h1", lang), t("news_lede", lang), [("", entries)], "\n".join(out), lang, "news")


# ---------------------------------------------------------------- the comparison

SOURCE_NAMES = {
    "cockpit": [("Project", "Projet"), ("Setup", "Installation"), "Applications", "Cockpit Client", ("Monitoring", "Supervision")],
    "webmin": [("Project", "Projet"), ("Downloads", "Téléchargements"), "FAQ", "GitHub"],
    "portainer": [("Server", "Serveur"), "Agent", "Documentation", ("Pricing", "Tarifs")],
    "mobaxterm": [("Features", "Fonctionnalités"), ("Editions", "Éditions"), "Documentation"],
    "termius": [("Product", "Produit"), ("Pricing", "Tarifs"), "Documentation"],
}


def compare(lang):
    def words(value):
        return esc(value if isinstance(value, str) else pick(value, lang))

    def cell(value, ours=False):
        kind = ' class="us"' if ours else ' class="none"' if value in (V.NL, V.NO) else ""
        return f"<td{kind}>{words(value)}</td>"

    bodies = []
    for _, title, rows in V.GROUPS:
        lines = []
        for name, *values in rows:
            if len(values) != len(V.ORDER) + 1:
                raise SystemExit(f"missing value in compare.py for {name}")
            lines.append(f'<tr><th scope="row">{words(name)}</th>{"".join(cell(v, i == 0) for i, v in enumerate(values))}</tr>')
        bodies.append(f'<tbody><tr class="part"><th scope="rowgroup" colspan="{len(V.ORDER) + 2}"><span>{words(title)}</span></th></tr>{"".join(lines)}</tbody>')
    heads = "".join(f'<th scope="col" id="{key}">{esc(V.NAMES[key])}</th>' for key in V.ORDER)
    sources = "".join(
        f"<div><dt>{esc(V.NAMES[key])}</dt><dd>" + "".join(
            f'<a href="{esc(url)}" target="_blank" rel="noopener nofollow">{words(name)}</a>'
            for url, name in zip(V.SOURCES[key], SOURCE_NAMES[key], strict=True)) + "</dd></div>" for key in V.ORDER)
    return f"""<div class="wrap top"><h1 id="cmp">{ended(t('compare_h1', lang))}</h1><p class="lede">{esc(t('compare_lede', lang))}</p></div>
<div class="wrap versus">
  <div class="scroll" role="region" tabindex="0" aria-labelledby="cmp"><table>
    <thead><tr><th scope="col">{esc(t('criteria', lang))}</th><th scope="col" id="kubo" class="us">Kubo</th>{heads}</tr></thead>
    {chr(10).join(bodies)}
  </table></div>
  <p class="fine">{esc(t('compare_checked', lang))} {go(C.COMMENT, t('compare_fix', lang))}</p>
  <section id="sources"><h2>{esc(t('compare_sources', lang))}</h2><dl>{sources}</dl></section>
</div>"""


# ---------------------------------------------------------------- the studio, and the page that does not exist

def gemmie(lang):
    about = "".join(f"<p>{esc(p)}</p>" for p in pick(C.T["gemmie_about"], lang))
    links = "".join(f'<li><a href="{url}"{outside(url)}><b>{esc(what)}</b><span>{esc(name)}</span></a></li>' for what, name, url in pick(C.T["links"], lang))
    return f"""<div class="wrap studio">
  <div><h1><span class="sr">Gemmie</span>{GEMMIE}</h1>{about}</div>
  <ul class="links">{links}</ul>
</div>
<section class="band"><div class="wrap">{request(lang)}</div></section>"""


def not_found(lang):
    return f"""<div class="wrap top lost"><p class="code">404</p><h1>{ended(t('nf_h1', lang))}</h1><p class="lede">{esc(t('nf_p', lang))}</p>
  <p class="acts">{button(path('home', lang), t('home', lang))}{go(path('screens', lang), t('nav_screens', lang))}</p></div>"""
