/* kubo.gemmi-e.com. Everything here is a bonus on top of a page that is complete without it: the screens,
   the downloads and the questions are all in the HTML. Nothing is loaded from anywhere else. */
(function(){
  'use strict';
  var root = document.documentElement;
  var FR = root.lang === 'fr';
  var calm = window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches;
  function $(s, n){ return (n || document).querySelector(s); }
  function $$(s, n){ return [].slice.call((n || document).querySelectorAll(s)); }
  function on(n, e, f, o){ if (n) n.addEventListener(e, f, o); }
  function opened(d){ if (d && !d.open) { if (d.showModal) d.showModal(); else d.setAttribute('open', ''); } }
  function shut(d){ if (d && d.open) { if (d.close) d.close(); else d.removeAttribute('open'); } }

  /* ---- the bar: the menu on a phone, and a language picked on purpose is kept ---- */
  var bar = $('.bar');
  on($('.menu'), 'click', function(){
    var open = bar.classList.toggle('open');
    this.setAttribute('aria-expanded', open ? 'true' : 'false');
  });
  $$('.nav a').forEach(function(a){ on(a, 'click', function(){ bar.classList.remove('open'); }); });
  $$('[data-lang-to]').forEach(function(a){
    on(a, 'click', function(){ try { localStorage.setItem('kubo-lang', a.getAttribute('data-lang-to')); } catch(e){} });
  });

  /* ---- a picture, full size ---- */
  var zoom = $('#zoom'), zoomImg = zoom && $('img', zoom), zoomCap = zoom && $('p', zoom);
  function enlarge(src, alt){
    if (!zoom) return;
    zoomImg.src = src; zoomImg.alt = alt || ''; zoomCap.textContent = alt || '';
    opened(zoom);
  }
  on(zoom, 'click', function(){ shut(zoom); });
  on(document, 'click', function(e){
    var img = e.target.closest && e.target.closest('img[data-full]');
    if (!img || img.closest('.scope') || img.closest('.thumbs')) return;
    enlarge(img.getAttribute('data-full'), img.alt);
  });

  /* ---- a gallery: thumbnails that put their picture in the large frame ---- */
  function gallery(box){
    var main = $('.main img', box) || $('figure img', box), cap = $('.cap', box) || $('figcaption', box);
    var thumbs = $$('.thumbs button', box);
    function show(i){
      var t = thumbs[i]; if (!t) return;
      main.src = t.getAttribute('data-src'); main.setAttribute('data-full', t.getAttribute('data-full'));
      main.alt = t.getAttribute('data-cap') || '';
      if (t.getAttribute('data-w')) { main.width = +t.getAttribute('data-w'); main.height = +t.getAttribute('data-h'); }
      if (cap) cap.textContent = t.getAttribute('data-cap') || '';
      thumbs.forEach(function(b, j){ b.setAttribute('aria-current', j === i ? 'true' : 'false'); });
      box._at = i;
    }
    thumbs.forEach(function(b, i){ on(b, 'click', function(){ show(i); }); });
    box._show = show; box._count = thumbs.length; box._at = 0;
    return box;
  }
  $$('[data-gallery]').forEach(gallery);

  /* ---- the screens on the home page, one group at a time; every card stays in the page ---- */
  var gtabs = $$('[data-group-tab]');
  function showGroup(key){
    gtabs.forEach(function(b){
      var me = b.getAttribute('data-group-tab') === key;
      b.setAttribute('aria-selected', me ? 'true' : 'false');
      b.tabIndex = me ? 0 : -1;
      var g = document.getElementById('g-' + b.getAttribute('data-group-tab'));
      if (g) g.hidden = !me;
    });
  }
  if (gtabs.length) {
    $('.group-tabs').hidden = false;
    $('#screens').classList.add('tabbed');
    gtabs.forEach(function(b, i){
      on(b, 'click', function(){ showGroup(b.getAttribute('data-group-tab')); });
      on(b, 'keydown', function(e){
        var d = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
        if (!d) return;
        var n = gtabs[(i + d + gtabs.length) % gtabs.length]; n.focus(); showGroup(n.getAttribute('data-group-tab'));
      });
    });
    showGroup(gtabs[0].getAttribute('data-group-tab'));
  }

  /* ---- the screens: a card opens its sheet; the address remembers which, so it can be shared ---- */
  var sheet = $('#sheet');
  var cards = $$('.scope[data-scope]');
  var current = -1, demoTimer = null;

  function stopDemo(){ if (demoTimer) { clearTimeout(demoTimer); demoTimer = null; } }
  function playDemo(list){
    stopDemo();
    var lines = $$('li', list);
    if (calm) { lines.forEach(function(l){ l.classList.remove('wait'); }); return; }
    lines.forEach(function(l){
      l.classList.add('wait');
      if (l.classList.contains('run')) { l._text = l._text || l.textContent; l.textContent = ''; }
    });
    var i = 0;
    function next(){
      if (i > 0) lines[i - 1].classList.remove('now');
      var l = lines[i++]; if (!l) return;
      l.classList.remove('wait');
      if (l.classList.contains('run')) {
        l.classList.add('now');
        var text = l._text, k = 0;
        (function type(){
          l.textContent = text.slice(0, ++k);
          if (k < text.length) { demoTimer = setTimeout(type, 16); } else { demoTimer = setTimeout(next, 260); }
        })();
      } else {
        demoTimer = setTimeout(next, l.classList.contains('out') ? 90 : 220);
      }
    }
    demoTimer = setTimeout(next, 350);
  }

  function openScope(i, keepPicture){
    if (!sheet || !cards[i]) return;
    current = i;
    var card = cards[i], id = card.getAttribute('data-scope');
    var grp = card.closest('[data-group]'); if (grp && grp.hidden) showGroup(grp.getAttribute('data-group'));
    var data = document.getElementById('d-' + id);
    if (!data) return;
    sheet.className = 'sheet ' + (card.className.match(/t-\w+/) || ['t-red'])[0];
    $('.word', sheet).textContent = card.getAttribute('data-word');
    $('h2', sheet).textContent = $('h3', card).textContent;
    $('.count', sheet).textContent = (i + 1) + ' / ' + cards.length;

    /* the pictures */
    var pics = $('.sheet-pics', sheet);
    var shots = $$('[data-shot]', data);
    var thumbs = $('.thumbs', pics);
    thumbs.innerHTML = '';
    shots.forEach(function(s){
      var b = document.createElement('button');
      b.type = 'button';
      ['src', 'full', 'cap', 'w', 'h'].forEach(function(k){ b.setAttribute('data-' + k, s.getAttribute('data-' + k) || ''); });
      b.setAttribute('aria-label', s.getAttribute('data-cap') || '');
      var t = document.createElement('img');
      t.src = s.getAttribute('data-thumb'); t.alt = ''; t.loading = 'lazy'; t.decoding = 'async';
      b.appendChild(t);
      thumbs.appendChild(b);
    });
    thumbs.hidden = shots.length < 2;
    gallery(pics);
    pics._show(0);

    /* the words, and what it sends */
    var text = $('.sheet-text', sheet);
    text.innerHTML = '';
    $$('.d-text > *', data).forEach(function(n){ text.appendChild(n.cloneNode(true)); });
    text.scrollTop = 0; pics.scrollTop = 0;

    var prev = cards[(i - 1 + cards.length) % cards.length], next = cards[(i + 1) % cards.length];
    $('[data-prev]', sheet).textContent = '‹ ' + $('h3', prev).textContent;
    $('[data-next]', sheet).textContent = $('h3', next).textContent + ' ›';

    opened(sheet);
    var demo = $('.term ol', text);
    if (demo) playDemo(demo);
    if (history.replaceState) history.replaceState(null, '', '#screen-' + id);
  }
  function closeScope(){
    stopDemo();
    shut(sheet);
  }
  cards.forEach(function(card, i){ on(card, 'click', function(e){ e.preventDefault(); openScope(i); }); });
  if (sheet) {
    on($('.x', sheet), 'click', closeScope);
    on($('[data-prev]', sheet), 'click', function(){ openScope((current - 1 + cards.length) % cards.length); });
    on($('[data-next]', sheet), 'click', function(){ openScope((current + 1) % cards.length); });
    on(sheet, 'close', function(){
      stopDemo();
      if (history.replaceState && /^#screen-/.test(location.hash)) history.replaceState(null, '', '#screens');
    });
    on(sheet, 'click', function(e){ if (e.target === sheet) closeScope(); });
    on(sheet, 'keydown', function(e){
      if (zoom && zoom.open) return;
      var pics = $('.sheet-pics', sheet);
      if (e.key === 'ArrowRight' && pics._count > 1) { pics._show((pics._at + 1) % pics._count); e.preventDefault(); }
      if (e.key === 'ArrowLeft' && pics._count > 1) { pics._show((pics._at - 1 + pics._count) % pics._count); e.preventDefault(); }
      if (e.key === 'PageDown') { openScope((current + 1) % cards.length); e.preventDefault(); }
      if (e.key === 'PageUp') { openScope((current - 1 + cards.length) % cards.length); e.preventDefault(); }
    });
  }
  function fromHash(){
    var m = /^#screen-([\w-]+)$/.exec(location.hash);
    if (!m) return;
    for (var i = 0; i < cards.length; i++) if (cards[i].getAttribute('data-scope') === m[1]) { openScope(i); return; }
  }
  fromHash();
  on(window, 'hashchange', fromHash);

  /* ---- downloads ----
     Every download goes through gemme-stats on this same host: /download/… counts the click, then sends the
     browser on to the file on GitHub Releases. These names never change between versions. */
  var DOWNLOAD_URL = "/download/Kubo-Setup.exe";
  var ZIP_URL      = "/download/Kubo-windows-portable.zip";
  /* The winget identifier, once Microsoft's index has accepted it. "" keeps the card hidden. */
  var WINGET_ID = "";
  /* The click counter, on this same host. It keeps counts and nothing else. "" switches it off. */
  var COUNTER_URL = "/api/count";
  /* Shown in the install commands until /_stats/public answers with the current version. */
  var LINUX_VERSION = root.getAttribute('data-version') || "";
  var STATS_URL = "/_stats/public";
  var LINKS = {
    exe:   DOWNLOAD_URL,
    zip:   ZIP_URL,
    deb:   "/download/kubo_amd64.deb",
    rpm:   "/download/kubo.x86_64.rpm",
    targz: "/download/Kubo-linux-x86_64.tar.gz",
    msi:   "/download/Kubo.msi",
    macarm: "/download/Kubo-macos-aarch64.dmg",
    macintel: "/download/Kubo-macos-x86_64.dmg"
  };
  $$('[data-download]').forEach(function(a){ a.href = DOWNLOAD_URL; });
  $$('[data-zip]').forEach(function(a){ a.href = ZIP_URL; });
  $$('[data-deb]').forEach(function(a){ a.href = LINKS.deb; });
  $$('[data-rpm]').forEach(function(a){ a.href = LINKS.rpm; });
  $$('[data-targz]').forEach(function(a){ a.href = LINKS.targz; });
  if (WINGET_ID) {
    $$('[data-winget-command]').forEach(function(c){ c.textContent = 'winget install ' + WINGET_ID; });
    $$('[data-winget-card]').forEach(function(c){ c.hidden = false; });
  }

  /* The download window: the visitor's system is marked and opened first, the choice stays theirs. */
  var getbox = $('#download');
  var ua = (navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || navigator.userAgent || '';
  var os = /mac|iphone|ipad/i.test(ua) ? 'mac' : /linux|x11|cros/i.test(ua) && !/android/i.test(ua) ? 'linux'
         : /win/i.test(ua) ? 'win' : null;
  var tabs = $$('[data-tab]');
  function showFiles(){
    if (!getbox) return;
    $('.files', getbox).hidden = false;
    $('.after', getbox).hidden = true;
  }
  function pick(name){
    tabs.forEach(function(t){
      var me = t.getAttribute('data-tab') === name;
      t.setAttribute('aria-selected', me ? 'true' : 'false');
      t.tabIndex = me ? 0 : -1;
      var pane = document.getElementById('pane-' + t.getAttribute('data-tab'));
      if (pane) pane.hidden = !me;
    });
    showFiles();
  }
  tabs.forEach(function(t, i){
    if (t.getAttribute('data-tab') === os) { var here = $('.here', t); if (here) here.hidden = false; }
    on(t, 'click', function(){ pick(t.getAttribute('data-tab')); });
    on(t, 'keydown', function(e){
      var d = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
      if (!d) return;
      var n = tabs[(i + d + tabs.length) % tabs.length]; n.focus(); pick(n.getAttribute('data-tab'));
    });
  });
  if (tabs.length) pick(os || 'win');
  function openGet(){
    if (!getbox) return;
    showFiles();
    opened(getbox);
    var sel = $('[data-tab][aria-selected="true"]', getbox); if (sel) sel.focus();
  }
  if (getbox) {
    on(document, 'click', function(e){
      var a = e.target.closest && e.target.closest('a[href]');
      if (!a) return;
      var href = a.getAttribute('href');
      if (href !== '#download' && !/\/#download$/.test(href)) return;
      e.preventDefault();
      if (bar) bar.classList.remove('open');
      openGet();
    });
    on($('.x', getbox), 'click', function(){ shut(getbox); });
    on(getbox, 'click', function(e){ if (e.target === getbox) shut(getbox); });
    on($('[data-back]', getbox), 'click', showFiles);
    on(getbox, 'close', function(){
      if (history.replaceState && location.hash === '#download') history.replaceState(null, '', location.pathname + location.search);
    });
    if (location.hash === '#download') openGet();
  }

  /* Counts, the current version and real sizes, read once. If it does not answer, the page stays as written. */
  var LIVE = { version: null, total: null, count: {}, size: {} };
  var locale = FR ? 'fr-FR' : 'en-US';
  function formatSize(bytes){
    var mb = bytes / 1048576, t = mb >= 100 ? String(Math.round(mb)) : mb.toFixed(1);
    return FR ? t.replace('.', ',') + ' Mo' : t + ' MB';
  }
  function bump(n){ n.classList.remove('bump'); void n.offsetWidth; n.classList.add('bump'); }
  function paint(changed){
    $$('[data-count]').forEach(function(n){
      var key = n.getAttribute('data-count'), c = LIVE.count[key];
      if (c == null) return;
      n.textContent = '↓ ' + c.toLocaleString(locale);
      n.hidden = false;
      if (key === changed) bump(n);
    });
    $$('[data-size]').forEach(function(n){
      var b = LIVE.size[n.getAttribute('data-size')];
      if (b) n.textContent = formatSize(b);
    });
    if (LIVE.total != null) {
      $$('[data-dl-total]').forEach(function(line){
        var n = $('[data-dl-total-n]', line);
        n.textContent = LIVE.total.toLocaleString(locale);
        line.hidden = false;
        if (changed) bump(n);
      });
    }
    if (LIVE.version) $$('[data-version]:not(html)').forEach(function(n){ n.textContent = 'v' + String(LIVE.version).replace(/^v/, ''); });
  }
  if (STATS_URL && window.fetch) {
    var keyByLink = {};
    Object.keys(LINKS).forEach(function(k){ keyByLink[LINKS[k]] = k; });
    fetch(STATS_URL, { cache: 'no-store' })
      .then(function(r){ return r.ok ? r.json() : null; })
      .then(function(data){
        var kubo = data && data.apps && data.apps.kubo;
        if (!kubo) return;
        LIVE.version = kubo.version;
        LIVE.total = kubo.downloads;
        (kubo.files || []).forEach(function(f){
          var key = keyByLink[new URL(f.link, location.href).pathname];
          if (!key) return;
          LIVE.count[key] = f.downloads;
          LIVE.size[key] = f.size;
        });
        paint();
      })
      .catch(function(){ /* the counters are a bonus, never a reason for the page to fail */ });
    var shown = function(e){
      var a = e.target.closest && e.target.closest('a[href^="/download/"]');
      var key = a && keyByLink[a.getAttribute('href')];
      if (!key || LIVE.total == null || LIVE.count[key] == null) return;
      LIVE.count[key]++; LIVE.total++;
      paint(key);
    };
    on(document, 'click', shown);
    on(document, 'auxclick', function(e){ if (e.button === 1) shown(e); });
  }

  /* Presses on GitHub and on the studio's site, counted with a beacon so the click is never delayed.
     Downloads are counted by /download/ itself, so they are left out here. */
  if (COUNTER_URL) {
    on(document, 'click', function(e){
      var n = e.target.closest && e.target.closest('a');
      if (!n) return;
      var href = n.getAttribute('href') || '', what = null;
      if (href.indexOf('/download/') === 0) return;
      if (href.indexOf('github.com') >= 0) what = 'github';
      else if (href.indexOf('gemmi-e.com/') >= 0 && href.indexOf('kubo.gemmi-e.com') < 0) what = 'portfolio';
      if (!what) return;
      try {
        var body = JSON.stringify({ what: what });
        if (navigator.sendBeacon) navigator.sendBeacon(COUNTER_URL, new Blob([body], { type: 'application/json' }));
        else fetch(COUNTER_URL, { method: 'POST', body: body, keepalive: true });
      } catch (err) { /* never a reason for a link not to work */ }
    }, true);
  }

  /* What to do with the file: three lines, shown while the download starts. */
  var SHEETS = {
    exe: { kind: "Installer", title: "Kubo-Setup.exe", note: "76.5 MB", steps: [
      "Run the file you just downloaded.",
      "If Windows warns about an unknown publisher, click <b>More info → Run anyway</b>.",
      "Open Kubo from the Start menu and enter your server address." ]},
    zip: { kind: "Portable", title: "No installation", note: "74.8 MB", steps: [
      "Unzip the folder anywhere.",
      "Run <code>Kubo.exe</code>. No administrator rights needed.",
      "Your servers and logs are stored in <code>%USERPROFILE%\\.kubo</code>." ]},
    macarm: { kind: "macOS · Apple Silicon", title: "Kubo for Apple Silicon", note: "78.2 MB", steps: [
      "Open <code>Kubo-macos-aarch64.dmg</code> and drag Kubo into Applications.",
      "Eject the disk image, then open Kubo from Applications.",
      "If macOS blocks the unsigned app, Control-click Kubo in Applications and choose <b>Open</b>." ]},
    macintel: { kind: "macOS · Intel", title: "Kubo for Intel", note: "79.9 MB", steps: [
      "Open <code>Kubo-macos-x86_64.dmg</code> and drag Kubo into Applications.",
      "Eject the disk image, then open Kubo from Applications.",
      "If macOS blocks the unsigned app, Control-click Kubo in Applications and choose <b>Open</b>." ]},
    deb: { kind: "Debian · Ubuntu", title: "The .deb", note: "57.9 MB", steps: [
      "<code>sudo apt install ./kubo_{v}_amd64.deb</code>",
      "Open Kubo from the applications menu, or run <code>/opt/kubo/bin/Kubo</code>.",
      "Uninstall with <code>sudo apt remove kubo</code>." ]},
    rpm: { kind: "Fedora · RHEL · openSUSE", title: "The .rpm", note: "76.5 MB", steps: [
      "<code>sudo dnf install ./kubo-{v}-1.x86_64.rpm</code>",
      "Open Kubo from the applications menu, or run <code>/opt/kubo/bin/Kubo</code>.",
      "Uninstall with <code>sudo dnf remove kubo</code>." ]},
    targz: { kind: "Portable", title: "The archive", note: "76.8 MB", steps: [
      "<code>tar -xzf Kubo-linux-x86_64.tar.gz</code>",
      "Run <code>./Kubo/bin/Kubo</code>. No root needed.",
      "Settings are stored in <code>~/.kubo</code>." ]},
    msi: { kind: "MSI", title: "Kubo.msi", note: "81.0 MB", steps: [
      "Double-click <code>Kubo.msi</code>, or run <code>msiexec /i Kubo.msi</code>.",
      "For a silent install: <code>msiexec /i Kubo.msi /qn</code>.",
      "Uninstall from Settings → Apps." ]},
    winget: { kind: "winget", title: "Copied", note: "Windows package manager", steps: [
      "Paste it into PowerShell or Windows Terminal.",
      "<code>winget upgrade</code> keeps Kubo up to date.",
      "Uninstall with <code>winget uninstall " + (WINGET_ID || "Gemmie.Kubo") + "</code>." ]}
  };
  var SHEETS_FR = {
    exe: { kind: "Installeur", title: "Kubo-Setup.exe", note: "76,5 Mo", steps: [
      "Lancez le fichier téléchargé.",
      "Si Windows signale un éditeur inconnu, cliquez sur <b>Informations complémentaires → Exécuter quand même</b>.",
      "Ouvrez Kubo depuis le menu Démarrer et entrez l'adresse de votre serveur." ]},
    zip: { kind: "Portable", title: "Sans installation", note: "74,8 Mo", steps: [
      "Décompressez le dossier où vous voulez.",
      "Lancez <code>Kubo.exe</code>. Aucun droit administrateur requis.",
      "Vos serveurs et vos journaux sont enregistrés dans <code>%USERPROFILE%\\.kubo</code>." ]},
    macarm: { kind: "macOS · Apple Silicon", title: "Kubo pour Apple Silicon", note: "78,2 Mo", steps: [
      "Ouvrez <code>Kubo-macos-aarch64.dmg</code> et glissez Kubo dans Applications.",
      "Éjectez l'image disque, puis ouvrez Kubo depuis Applications.",
      "Si macOS bloque l'application non signée, faites un clic avec Contrôle sur Kubo dans Applications, puis choisissez <b>Ouvrir</b>." ]},
    macintel: { kind: "macOS · Intel", title: "Kubo pour Intel", note: "79,9 Mo", steps: [
      "Ouvrez <code>Kubo-macos-x86_64.dmg</code> et glissez Kubo dans Applications.",
      "Éjectez l'image disque, puis ouvrez Kubo depuis Applications.",
      "Si macOS bloque l'application non signée, faites un clic avec Contrôle sur Kubo dans Applications, puis choisissez <b>Ouvrir</b>." ]},
    deb: { kind: "Debian · Ubuntu", title: "Le .deb", note: "57,9 Mo", steps: [
      "<code>sudo apt install ./kubo_{v}_amd64.deb</code>",
      "Ouvrez Kubo depuis le menu des applications, ou lancez <code>/opt/kubo/bin/Kubo</code>.",
      "Désinstallation : <code>sudo apt remove kubo</code>." ]},
    rpm: { kind: "Fedora · RHEL · openSUSE", title: "Le .rpm", note: "76,5 Mo", steps: [
      "<code>sudo dnf install ./kubo-{v}-1.x86_64.rpm</code>",
      "Ouvrez Kubo depuis le menu des applications, ou lancez <code>/opt/kubo/bin/Kubo</code>.",
      "Désinstallation : <code>sudo dnf remove kubo</code>." ]},
    targz: { kind: "Portable", title: "L'archive", note: "76,8 Mo", steps: [
      "<code>tar -xzf Kubo-linux-x86_64.tar.gz</code>",
      "Lancez <code>./Kubo/bin/Kubo</code>. Pas besoin de root.",
      "Les réglages sont enregistrés dans <code>~/.kubo</code>." ]},
    msi: { kind: "MSI", title: "Kubo.msi", note: "81,0 Mo", steps: [
      "Double-cliquez sur <code>Kubo.msi</code>, ou lancez <code>msiexec /i Kubo.msi</code>.",
      "Installation silencieuse : <code>msiexec /i Kubo.msi /qn</code>.",
      "Désinstallation depuis Paramètres → Applications." ]},
    winget: { kind: "winget", title: "Copié", note: "Gestionnaire de paquets Windows", steps: [
      "Collez la commande dans PowerShell ou Windows Terminal.",
      "<code>winget upgrade</code> garde Kubo à jour.",
      "Désinstallation : <code>winget uninstall " + (WINGET_ID || "Gemmie.Kubo") + "</code>." ]}
  };
  /* After a file is picked, the window says what to do with it while the download starts. */
  if (getbox) {
    on(getbox, 'click', function(e){
      var t = e.target.closest && e.target.closest('[data-explain]');
      if (!t) return;
      var key = t.getAttribute('data-explain');
      var data = (FR ? SHEETS_FR : SHEETS)[key];
      if (!data) return;
      var after = $('.after', getbox);
      var version = String(LIVE.version || LINUX_VERSION || '0.0.0').replace(/^v/, '');
      $('.kind', after).textContent = data.kind;
      $('h3', after).textContent = data.title;
      $('.size', after).textContent = LIVE.size[key] ? formatSize(LIVE.size[key]) : data.note;
      $('.started', after).hidden = key === 'winget';
      $('ol', after).innerHTML = data.steps.map(function(s){ return '<li><span>' + s.replace(/\{v\}/g, version) + '</span></li>'; }).join('');
      /* the download still starts: this explains, it does not stand in the way */
      setTimeout(function(){ $('.files', getbox).hidden = true; after.hidden = false; $('[data-back]', after).focus(); }, 60);
    });
  }

  /* ---- copy a line, and say so where the button was ---- */
  var WORDS = FR ? { copy: 'copier', copied: 'copié', select: 'sélectionnez' } : { copy: 'copy', copied: 'copied', select: 'select it' };
  $$('[data-copy]').forEach(function(b){
    var source = $(b.getAttribute('data-copy'));
    on(b, 'click', function(){
      if (!source || !navigator.clipboard) { b.textContent = WORDS.select; return; }
      navigator.clipboard.writeText(source.textContent.trim())
        .then(function(){ b.textContent = WORDS.copied; })
        .catch(function(){ b.textContent = WORDS.select; })
        .then(function(){ setTimeout(function(){ b.textContent = WORDS.copy; }, 1800); });
    });
  });

  /* ---- the library: the chapter being read is lit in the margin ---- */
  var toc = $$('.toc a[href^="#"]');
  if (toc.length && 'IntersectionObserver' in window) {
    var byId = {};
    toc.forEach(function(a){ byId[a.getAttribute('href').slice(1)] = a; });
    var seen = new IntersectionObserver(function(entries){
      entries.forEach(function(en){
        if (!en.isIntersecting) return;
        toc.forEach(function(a){ a.classList.remove('on'); });
        var a = byId[en.target.id]; if (a) a.classList.add('on');
      });
    }, { rootMargin: '-20% 0px -70% 0px' });
    Object.keys(byId).forEach(function(id){ var n = document.getElementById(id); if (n) seen.observe(n); });
  }
})();
