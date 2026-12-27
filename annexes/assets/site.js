/* kubo.gemmi-e.com. Everything here is a bonus on top of pages that are complete without it: the screens, the
   library, the comparison and the downloads are all in the HTML. Nothing is loaded from anywhere else. */
(function(){
  'use strict';
  var root = document.documentElement;
  var FR = root.lang === 'fr';
  var HOME = FR ? '/fr/' : '/';
  var MOVED = {"screens":{"health":"server","nginx":"editor","scripts":"editor","redis":"databases","users":"access","terminal":"server"},"chapters":{"en":{"health":"the-server","scripts":"the-editor"},"fr":{"sante":"le-serveur","scripts":"l-editeur"}}};
  var calm = window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches;
  function $(s, n){ return (n || document).querySelector(s); }
  function $$(s, n){ return [].slice.call((n || document).querySelectorAll(s)); }
  function on(n, e, f, o){ if (n) n.addEventListener(e, f, o); }
  function opened(d){ if (d && !d.open) { if (d.showModal) d.showModal(); else d.setAttribute('open', ''); } }
  function shut(d){ if (d && d.open) { if (d.close) d.close(); else d.removeAttribute('open'); } }

  /* ---- addresses of the former site ---- */
  (function(){
    var was = /^#screen-([\w-]+)$/.exec(location.hash), page = document.body.getAttribute('data-page');
    if (was) location.replace(HOME + 'screens.html#' + (MOVED.screens[was[1]] || was[1]));
    else if (!page && location.hash === '#news') location.replace(HOME + 'news.html');
    else if (page === 'library') {
      var now = MOVED.chapters[root.lang][location.hash.slice(1)];
      if (now) history.replaceState(null, '', '#' + now);
    }
  })();

  /* ---- the bar: the menu on a phone, and a language picked on purpose is kept, on the same part of the page ---- */
  var bar = $('.bar');
  on($('.menu'), 'click', function(){
    var open = bar.classList.toggle('open');
    this.setAttribute('aria-expanded', open ? 'true' : 'false');
  });
  $$('[data-lang-to]').forEach(function(a){
    on(a, 'click', function(){
      try { localStorage.setItem('kubo-lang', a.getAttribute('data-lang-to')); } catch(e){}
      if (document.body.getAttribute('data-page') !== 'library') a.hash = location.hash;
    });
  });

  /* ---- the drawing of the first screen: a command is typed, its part is drawn ---- */
  var map = $('.map');
  if (map) {
    var line = $('.prompt code'), buttons = $$('[data-lit]').filter(function(b){ return b !== map; }), timer = null, over = false;
    var part = function(key){ return $('[data-part="' + key + '"]', map); };
    var finish = function(){
      clearTimeout(timer); over = true;
      $$('[data-part]', map).forEach(function(g){ g.classList.add('on'); });
      map.classList.add('done');
    };
    var light = function(b){
      if (!over) finish();
      buttons.forEach(function(o){ o.classList.toggle('lit', o === b); });
      $$('[data-part]', map).forEach(function(g){ g.classList.toggle('lit', !!b && g.getAttribute('data-part') === b.getAttribute('data-lit')); });
      if (b) { map.setAttribute('data-lit', ''); line.textContent = b.textContent; }
      else { map.removeAttribute('data-lit'); line.textContent = ''; }
    };
    buttons.forEach(function(b){
      on(b, 'mouseenter', function(){ if (over) light(b); });
      on(b, 'mouseleave', function(){ if (over) light(null); });
      on(b, 'focus', function(){ if (b.matches(':focus-visible')) light(b); });
      on(b, 'blur', function(){ if (over) light(null); });
      on(b, 'click', function(){ light(b); });
    });
    if (calm) finish();
    else {
      var step = 0;
      var play = function(){
        var b = buttons[step++];
        if (!b) { line.textContent = ''; over = true; map.classList.add('done'); return; }
        var text = b.textContent, k = 0;
        (function type(){
          line.textContent = text.slice(0, ++k);
          if (k < text.length) { timer = setTimeout(type, 34); return; }
          timer = setTimeout(function(){
            var g = part(b.getAttribute('data-lit')); if (g) g.classList.add('on');
            timer = setTimeout(play, 780);
          }, 160);
        })();
      };
      timer = setTimeout(play, 450);
    }
  }

  /* ---- the screens on the home page ---- */
  var stage = $$('[data-stage]');
  function showStage(id){
    stage.forEach(function(a){ var me = a.getAttribute('data-stage') === id; a.setAttribute('aria-selected', me ? 'true' : 'false'); a.tabIndex = me ? 0 : -1; });
    $$('[data-stage-of]').forEach(function(f){ f.hidden = f.getAttribute('data-stage-of') !== id; });
  }
  stage.forEach(function(a, i){
    var id = a.getAttribute('data-stage');
    on(a, 'click', function(e){ if (e.ctrlKey || e.metaKey || e.shiftKey) return; e.preventDefault(); showStage(id); });
    on(a, 'pointerenter', function(){ var im = $('[data-stage-of="' + id + '"] img'); if (im) im.loading = 'eager'; });
    on(a, 'keydown', function(e){
      var d = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
      if (!d) return;
      e.preventDefault();
      var n = stage[(i + d + stage.length) % stage.length]; showStage(n.getAttribute('data-stage')); n.focus();
    });
  });

  /* ---- a page read one part at a time. The others stay in the page: a search in it still finds them ---- */
  var panes = $('[data-panes]');
  if (panes) {
    var parts = $$('[data-pane]', panes), links = $$('[data-pane-link]');
    var show = function(id, scroll){
      var found = parts.some(function(p){ return p.id === id; });
      if (!found) { if (id) return false; id = parts[0].id; }
      parts.forEach(function(p){ if (p.id === id) p.removeAttribute('hidden'); else p.setAttribute('hidden', 'until-found'); });
      links.forEach(function(a){
        if (a.getAttribute('data-pane-link') === id) {
          a.setAttribute('aria-current', 'true');
          var box = a.closest('.side');
          if (box) {
            var r = a.getBoundingClientRect(), s = box.getBoundingClientRect();
            if (box.scrollWidth > box.clientWidth) box.scrollLeft += r.left - s.left - 24;
            else if (r.top < s.top || r.bottom > s.bottom) box.scrollTop += r.top - s.top - 60;
          }
        } else a.removeAttribute('aria-current');
      });
      if (scroll) {
        panes.classList.add('moved');
        var top = panes.getBoundingClientRect().top + scrollY - ($('.side') && innerWidth <= 920 ? 140 : 100);
        if ($('.picker')) top = Math.min(scrollY, top);
        scrollTo(0, Math.max(0, top));
      }
      return true;
    };
    panes.classList.add('ready');
    show(decodeURIComponent(location.hash.slice(1)), false) || show('', false);
    on(document, 'click', function(e){
      var a = e.target.closest && e.target.closest('a[href^="#"]');
      if (!a || e.ctrlKey || e.metaKey || e.shiftKey) return;
      var id = a.getAttribute('href').slice(1);
      if (id === 'download' || id === 'main') return;
      if (show(id, true)) { e.preventDefault(); if (location.hash !== '#' + id) history.pushState(null, '', '#' + id); }
    });
    on(window, 'popstate', function(){ show(decodeURIComponent(location.hash.slice(1)), false) || show('', false); });
    parts.forEach(function(p){ on(p, 'beforematch', function(){ show(p.id, false); }); });
  }
  /* an older version, opened from its address */
  function unfold(){ var d = location.hash.length > 1 && document.getElementById(decodeURIComponent(location.hash.slice(1))); if (d && d.tagName === 'DETAILS') { d.open = true; d.scrollIntoView(); } }
  unfold(); on(window, 'hashchange', unfold);

  /* ---- pictures: a thumbnail takes the large frame, the large one opens at full size ---- */
  $$('.gallery').forEach(function(box){
    var main = $('.window img', box), cap = $('figcaption', box), thumbs = $$('.thumbs a', box);
    thumbs.forEach(function(a){
      on(a, 'click', function(e){
        if (e.ctrlKey || e.metaKey || e.shiftKey) return;
        e.preventDefault();
        main.width = +a.getAttribute('data-w'); main.height = +a.getAttribute('data-h');
        main.src = a.getAttribute('href'); main.setAttribute('data-full', a.getAttribute('href'));
        main.alt = cap.textContent = a.getAttribute('data-cap');
        thumbs.forEach(function(o){ if (o === a) o.setAttribute('aria-current', 'true'); else o.removeAttribute('aria-current'); });
      });
    });
  });
  var zoom = $('#zoom'), zoomImg = zoom && $('img', zoom), zoomCap = zoom && $('p', zoom);
  on(zoom, 'click', function(){ shut(zoom); });
  on(document, 'click', function(e){
    var img = e.target.closest && e.target.closest('.window img[data-full]');
    if (!img || !zoom) return;
    zoomImg.src = img.getAttribute('data-full'); zoomImg.alt = zoomCap.textContent = img.alt || '';
    opened(zoom);
  });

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

  /* The download window: the visitor's system is opened first, the choice stays theirs. */
  var getbox = $('#download');
  var ua = (navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || navigator.userAgent || '';
  var os = /mac|iphone|ipad/i.test(ua) ? 'mac' : /linux|x11|cros/i.test(ua) && !/android/i.test(navigator.userAgent) ? 'linux'
         : /win/i.test(ua) ? 'win' : null;
  $$('[data-get]').forEach(function(b){ var say = JSON.parse(b.getAttribute('data-get'))[os]; if (say) $('span', b).textContent = say; });
  var tabs = $$('[data-tab]');
  function showFiles(){
    if (!getbox) return;
    $('.files', getbox).hidden = false;
    $('.after', getbox).hidden = true;
    getbox.classList.remove('sent');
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
    exe: { kind: "Installer", title: "Kubo-Setup.exe", note: "84.5 MB", steps: [
      "Run the file you just downloaded.",
      "If Windows warns about an unknown publisher, click <b>More info → Run anyway</b>.",
      "Open Kubo from the Start menu and enter your server address." ]},
    zip: { kind: "Portable", title: "No installation", note: "82.8 MB", steps: [
      "Unzip the folder anywhere.",
      "Run <code>Kubo.exe</code>. No administrator rights needed.",
      "Your servers and logs are stored in <code>%USERPROFILE%\\.kubo</code>." ]},
    macarm: { kind: "macOS · Apple Silicon", title: "Kubo for Apple Silicon", note: "86.2 MB", steps: [
      "Open <code>Kubo-macos-aarch64.dmg</code> and drag Kubo into Applications.",
      "Eject the disk image, then open Kubo from Applications.",
      "If macOS blocks the unsigned app, Control-click Kubo in Applications and choose <b>Open</b>." ]},
    macintel: { kind: "macOS · Intel", title: "Kubo for Intel", note: "87.6 MB", steps: [
      "Open <code>Kubo-macos-x86_64.dmg</code> and drag Kubo into Applications.",
      "Eject the disk image, then open Kubo from Applications.",
      "If macOS blocks the unsigned app, Control-click Kubo in Applications and choose <b>Open</b>." ]},
    deb: { kind: "Debian · Ubuntu", title: "The .deb", note: "65.7 MB", steps: [
      "<code>sudo apt install ./kubo_{v}_amd64.deb</code>",
      "Open Kubo from the applications menu, or run <code>/opt/kubo/bin/Kubo</code>.",
      "Uninstall with <code>sudo apt remove kubo</code>." ]},
    rpm: { kind: "Fedora · RHEL · openSUSE", title: "The .rpm", note: "65.7 MB", steps: [
      "<code>sudo dnf install ./kubo-{v}-1.x86_64.rpm</code>",
      "Open Kubo from the applications menu, or run <code>/opt/kubo/bin/Kubo</code>.",
      "Uninstall with <code>sudo dnf remove kubo</code>." ]},
    targz: { kind: "Portable", title: "The archive", note: "84.8 MB", steps: [
      "<code>tar -xzf Kubo-linux-x86_64.tar.gz</code>",
      "Run <code>./Kubo/bin/Kubo</code>. No root needed.",
      "Settings are stored in <code>~/.kubo</code>." ]},
    msi: { kind: "MSI", title: "Kubo.msi", note: "84.0 MB", steps: [
      "Double-click <code>Kubo.msi</code>, or run <code>msiexec /i Kubo.msi</code>.",
      "For a silent install: <code>msiexec /i Kubo.msi /qn</code>.",
      "Uninstall from Settings → Apps." ]},
    winget: { kind: "winget", title: "Copied", note: "Windows package manager", steps: [
      "Paste it into PowerShell or Windows Terminal.",
      "<code>winget upgrade</code> keeps Kubo up to date.",
      "Uninstall with <code>winget uninstall " + (WINGET_ID || "Gemmie.Kubo") + "</code>." ]}
  };
  var SHEETS_FR = {
    exe: { kind: "Installeur", title: "Kubo-Setup.exe", note: "84,5 Mo", steps: [
      "Lancez le fichier téléchargé.",
      "Si Windows signale un éditeur inconnu, cliquez sur <b>Informations complémentaires → Exécuter quand même</b>.",
      "Ouvrez Kubo depuis le menu Démarrer et entrez l'adresse de votre serveur." ]},
    zip: { kind: "Portable", title: "Sans installation", note: "82,8 Mo", steps: [
      "Décompressez le dossier où vous voulez.",
      "Lancez <code>Kubo.exe</code>. Aucun droit administrateur requis.",
      "Vos serveurs et vos journaux sont enregistrés dans <code>%USERPROFILE%\\.kubo</code>." ]},
    macarm: { kind: "macOS · Apple Silicon", title: "Kubo pour Apple Silicon", note: "86,2 Mo", steps: [
      "Ouvrez <code>Kubo-macos-aarch64.dmg</code> et glissez Kubo dans Applications.",
      "Éjectez l'image disque, puis ouvrez Kubo depuis Applications.",
      "Si macOS bloque l'application non signée, faites un clic avec Contrôle sur Kubo dans Applications, puis choisissez <b>Ouvrir</b>." ]},
    macintel: { kind: "macOS · Intel", title: "Kubo pour Intel", note: "87,6 Mo", steps: [
      "Ouvrez <code>Kubo-macos-x86_64.dmg</code> et glissez Kubo dans Applications.",
      "Éjectez l'image disque, puis ouvrez Kubo depuis Applications.",
      "Si macOS bloque l'application non signée, faites un clic avec Contrôle sur Kubo dans Applications, puis choisissez <b>Ouvrir</b>." ]},
    deb: { kind: "Debian · Ubuntu", title: "Le .deb", note: "65,7 Mo", steps: [
      "<code>sudo apt install ./kubo_{v}_amd64.deb</code>",
      "Ouvrez Kubo depuis le menu des applications, ou lancez <code>/opt/kubo/bin/Kubo</code>.",
      "Désinstallation : <code>sudo apt remove kubo</code>." ]},
    rpm: { kind: "Fedora · RHEL · openSUSE", title: "Le .rpm", note: "65,7 Mo", steps: [
      "<code>sudo dnf install ./kubo-{v}-1.x86_64.rpm</code>",
      "Ouvrez Kubo depuis le menu des applications, ou lancez <code>/opt/kubo/bin/Kubo</code>.",
      "Désinstallation : <code>sudo dnf remove kubo</code>." ]},
    targz: { kind: "Portable", title: "L'archive", note: "84,8 Mo", steps: [
      "<code>tar -xzf Kubo-linux-x86_64.tar.gz</code>",
      "Lancez <code>./Kubo/bin/Kubo</code>. Pas besoin de root.",
      "Les réglages sont enregistrés dans <code>~/.kubo</code>." ]},
    msi: { kind: "MSI", title: "Kubo.msi", note: "84,0 Mo", steps: [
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
      setTimeout(function(){ $('.files', getbox).hidden = true; after.hidden = false; getbox.classList.add('sent'); $('[data-back]', after).focus({ preventScroll: true }); getbox.scrollTop = 0; }, 60);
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
})();
