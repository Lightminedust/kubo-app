/* kubo.gemmi-e.com. Everything here is a bonus on top of pages that are complete without it.
   Nothing is loaded from anywhere else. */
(function(){
  'use strict';
  var root = document.documentElement, FR = root.lang === 'fr', page = document.body.getAttribute('data-page');
  var MOVED = {/* moved */};
  function $(s, n){ return (n || document).querySelector(s); }
  function $$(s, n){ return [].slice.call((n || document).querySelectorAll(s)); }
  function on(n, e, f, o){ if (n) n.addEventListener(e, f, o); }
  function plain(e){ return !(e.ctrlKey || e.metaKey || e.shiftKey || e.altKey || e.button); }
  function anchor(){ try { return decodeURIComponent(location.hash.slice(1)); } catch(e) { return ''; } }
  function opened(d){ if (d.showModal) d.showModal(); else d.setAttribute('open', ''); }

  /* ---- addresses of the former site, and the bare address of this page ---- */
  (function(){
    var was = /^screen-([\w-]+)$/.exec(anchor());
    if (was) { location.replace('screens.html#' + (MOVED.screens[was[1]] || was[1])); return; }
    if (page === 'home' && /^(screens|news|gemmie)$/.test(anchor())) { location.replace(anchor() + '.html'); return; }
    var hash = location.hash;
    if (page === 'library') {
      var part = { 'part-start': 0, 'part-screens': 4, 'part-reference': 18 }[anchor()];
      var now = part == null ? MOVED.chapters[root.lang][anchor()] : MOVED.library[root.lang][part];
      if (now) hash = '#' + now;
    }
    if (location.protocol !== 'file:' && (location.search || hash !== location.hash)) {
      history.replaceState(null, '', location.pathname + hash);
      var target = hash.length > 1 && document.getElementById(hash.slice(1));
      if (target) target.scrollIntoView();
    }
  })();

  /* ---- the bar ---- */
  var bar = $('.bar'), menu = $('.menu');
  function lined(){ root.classList.toggle('scrolled', scrollY > 8); }
  lined(); on(window, 'scroll', lined, { passive: true });
  function unfold(open){ bar.classList.toggle('open', open); menu.setAttribute('aria-expanded', String(open)); }
  on(menu, 'click', function(){ unfold(!bar.classList.contains('open')); });
  on(document, 'click', function(e){ if (!e.target.closest('.bar') || e.target.closest('.bar a')) unfold(false); });
  on(document, 'keydown', function(e){ if (e.key === 'Escape' && bar.classList.contains('open')) { unfold(false); menu.focus(); } });

  /* a language picked on purpose is kept, and opens on the same part of the page */
  $$('[data-lang]').forEach(function(a){
    on(a, 'click', function(){
      var to = a.getAttribute('data-lang'), hash = anchor();
      try { localStorage.setItem('kubo-lang', to); } catch(e) {}
      if (page === 'library' && hash) hash = MOVED.library[to][MOVED.library[root.lang].indexOf(hash)] || '';
      a.hash = hash;
    });
  });

  /* ---- home: the window under each background ---- */
  var frame = $('.frame');
  $$('[data-look]').forEach(function(a, _, all){
    function fetched(){ var im = new Image(); im.src = a.href; return im; }
    on(a, 'pointerenter', fetched);
    on(a, 'click', function(e){
      if (!plain(e)) return;
      e.preventDefault();
      all.forEach(function(o){ if (o === a) o.setAttribute('aria-current', 'true'); else o.removeAttribute('aria-current'); });
      root.style.setProperty('--cursor', a.getAttribute('data-look'));
      var old = $('img', frame), im = old.cloneNode(false);
      im.className = 'over';
      im.alt = 'Kubo, ' + a.textContent.trim();
      im.removeAttribute('fetchpriority');
      im.src = a.href;
      im.decode().catch(function(){}).then(function(){
        if (a.getAttribute('aria-current') !== 'true') return;
        frame.appendChild(im);
        setTimeout(function(){ $$('img', frame).forEach(function(o){ if (o !== frame.lastElementChild) o.remove(); }); }, 600);
      });
    });
  });

  /* ---- contents at the side: where the reader is ---- */
  var index = $('.index');
  if (index) {
    var links = $$('a', index), parts = links.map(function(a){ return document.getElementById(a.hash.slice(1)); }), last = null;
    var where = function(){
      var line = innerHeight * .32, i = 0;
      parts.forEach(function(p, n){ if (p && p.getBoundingClientRect().top <= line) i = n; });
      if (scrollY + innerHeight >= root.scrollHeight - 4 && links[i] !== last) i = Math.max(i, links.indexOf(last));
      if (links[i] === last) return;
      if (last) last.removeAttribute('aria-current');
      last = links[i];
      last.setAttribute('aria-current', 'true');
      var a = last.getBoundingClientRect(), b = index.getBoundingClientRect();
      if (index.scrollWidth > index.clientWidth + 2) index.scrollTo({ left: index.scrollLeft + a.left - b.left - 24 });
      else if (a.top < b.top + 24 || a.bottom > b.bottom - 24) index.scrollTop += a.top - b.top - b.height / 2;
    };
    var asked = false;
    on(window, 'scroll', function(){ if (!asked) { asked = true; requestAnimationFrame(function(){ asked = false; where(); }); } }, { passive: true });
    on(window, 'resize', where);
    where();
  }

  /* an older version, opened from its address */
  function older(){ var d = anchor() && document.getElementById(anchor()); if (d && d.tagName === 'DETAILS') { d.open = true; d.scrollIntoView(); } }
  older(); on(window, 'hashchange', older);
  if (page === 'news') $$('.index a').forEach(function(a){ on(a, 'click', function(){ var d = document.getElementById(a.hash.slice(1)); if (d.tagName === 'DETAILS') d.open = true; }); });

  /* ---- pictures: a small one takes the large frame, the large one opens at its real size ---- */
  $$('.gallery').forEach(function(box){
    var main = $('.shot', box), im = $('img', main), small = $$('.strip a', box);
    small.forEach(function(a){
      on(a, 'click', function(e){
        if (!plain(e)) return;
        e.preventDefault();
        im.width = a.getAttribute('data-w'); im.height = a.getAttribute('data-h');
        im.src = main.href = a.href;
        im.alt = a.getAttribute('aria-label');
        small.forEach(function(o){ if (o === a) o.setAttribute('aria-current', 'true'); else o.removeAttribute('aria-current'); });
      });
    });
  });
  var zoom = $('#zoom'), view = $('div', zoom), full = $('img', zoom);
  function big(yes, x, y){
    zoom.classList.toggle('big', yes);
    full.style.width = yes ? full.naturalWidth / (innerWidth < 900 ? 2 : 1) + 'px' : '';
    if (yes) { view.scrollLeft = x * full.offsetWidth - view.clientWidth / 2; view.scrollTop = y * full.offsetHeight - view.clientHeight / 2; }
  }
  on(document, 'click', function(e){
    var a = e.target.closest('.shot');
    if (!a || !plain(e)) return;
    e.preventDefault();
    full.src = a.href; full.alt = $('img', a).alt;
    big(false);
    opened(zoom);
    if (innerWidth < 900) full.decode().catch(function(){}).then(function(){ big(true, 0, 0); });
  });
  on(view, 'click', function(e){
    if (e.target !== full) { zoom.close(); return; }
    var r = full.getBoundingClientRect(), more = full.naturalWidth > r.width + 4;
    if (innerWidth < 900) zoom.close();
    else big(more && !zoom.classList.contains('big'), (e.clientX - r.left) / r.width, (e.clientY - r.top) / r.height);
  });
  $$('dialog').forEach(function(d){
    on($('[data-close]', d), 'click', function(){ d.close(); });
    on(d, 'click', function(e){ if (e.target === d) d.close(); });
  });

  /* ---- downloads ----
     Every download goes through /download/… on this same host: it counts the click, then sends the browser on to
     the file on GitHub Releases. These names never change between versions. */
  var here = location.hostname === 'kubo.gemmi-e.com';
  var VERSION = root.getAttribute('data-version');
  /* The winget identifier, once Microsoft's index has accepted it. "" keeps the line hidden. */
  var WINGET_ID = '';
  if (!here) $$('a[href^="/download/"]').forEach(function(a){ a.href = 'https://kubo.gemmi-e.com' + a.getAttribute('href'); });
  if (WINGET_ID) $$('.winget').forEach(function(line){ $('code', line).textContent = 'winget install ' + WINGET_ID; line.hidden = false; });

  /* the visitor's system, marked with the cursor */
  var ua = (navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || '';
  var mine = /android|iphone|ipad/i.test(navigator.userAgent) ? '' : /mac/i.test(ua) ? 'macOS' : /win/i.test(ua) ? 'Windows' : /linux|x11/i.test(ua) ? 'Linux' : '';
  $$('.systems h3').forEach(function(h){ if (mine && h.textContent.indexOf(mine) === 0) h.parentNode.classList.add('yours'); });

  /* what to do with the file, while it comes */
  var STEPS = FR ? {
    exe: ['Lancez le fichier téléchargé.', 'Si Windows signale un éditeur inconnu : <b>Informations complémentaires → Exécuter quand même</b>.', "Ouvrez Kubo depuis le menu Démarrer et entrez l'adresse de votre serveur."],
    zip: ['Décompressez le dossier où vous voulez.', 'Lancez <code>Kubo.exe</code>. Aucun droit administrateur requis.', 'Vos serveurs et vos journaux sont enregistrés dans <code>%USERPROFILE%\\.kubo</code>.'],
    msi: ['Lancez le fichier téléchargé.', 'Installation silencieuse : <code>msiexec /i Kubo-{v}.msi /qn</code>', 'Désinstallation : Paramètres → Applications.'],
    macarm: ["Ouvrez l'image disque et glissez Kubo dans Applications.", 'La première fois, clic avec Contrôle sur Kubo, puis <b>Ouvrir</b>.', "Entrez l'adresse de votre serveur."],
    deb: ['<code>sudo apt install ./kubo_{v}_amd64.deb</code>', 'Ouvrez Kubo depuis le menu des applications.', 'Désinstallation : <code>sudo apt remove kubo</code>'],
    rpm: ['<code>sudo dnf install ./kubo-{v}-1.x86_64.rpm</code>', 'Ouvrez Kubo depuis le menu des applications.', 'Désinstallation : <code>sudo dnf remove kubo</code>'],
    targz: ['<code>tar -xzf Kubo-linux-x86_64.tar.gz</code>', '<code>./Kubo/bin/Kubo</code>', 'Les réglages sont enregistrés dans <code>~/.kubo</code>.'],
    winget: ['Collez la commande dans PowerShell ou dans le Terminal Windows.', '<code>winget upgrade</code> garde Kubo à jour.']
  } : {
    exe: ['Run the downloaded file.', 'If Windows warns about an unknown publisher: <b>More info → Run anyway</b>.', 'Open Kubo from the Start menu and enter the address of your server.'],
    zip: ['Unzip the folder anywhere.', 'Run <code>Kubo.exe</code>. No administrator rights needed.', 'Your servers and logs are stored in <code>%USERPROFILE%\\.kubo</code>.'],
    msi: ['Run the downloaded file.', 'Silent install: <code>msiexec /i Kubo-{v}.msi /qn</code>', 'Uninstall: Settings → Apps.'],
    macarm: ['Open the disk image and drag Kubo into Applications.', 'The first time, Control-click Kubo and choose <b>Open</b>.', 'Enter the address of your server.'],
    deb: ['<code>sudo apt install ./kubo_{v}_amd64.deb</code>', 'Open Kubo from the applications menu.', 'Uninstall: <code>sudo apt remove kubo</code>'],
    rpm: ['<code>sudo dnf install ./kubo-{v}-1.x86_64.rpm</code>', 'Open Kubo from the applications menu.', 'Uninstall: <code>sudo dnf remove kubo</code>'],
    targz: ['<code>tar -xzf Kubo-linux-x86_64.tar.gz</code>', '<code>./Kubo/bin/Kubo</code>', 'Settings are stored in <code>~/.kubo</code>.'],
    winget: ['Paste the command into PowerShell or Windows Terminal.', '<code>winget upgrade</code> keeps Kubo up to date.']
  };
  STEPS.macintel = STEPS.macarm;
  var after = $('#after');
  $$('[data-get]').forEach(function(a){
    on(a, 'click', function(){
      var key = a.getAttribute('data-get');
      $('h2', after).textContent = $('code', a.parentNode).textContent;
      $('.started', after).hidden = key === 'winget';
      $('ol', after).innerHTML = STEPS[key].map(function(s){ return '<li><span>' + s.replace(/\{v\}/g, VERSION) + '</span></li>'; }).join('');
      if (key === 'winget' && navigator.clipboard) navigator.clipboard.writeText('winget install ' + WINGET_ID);
      /* the download has started: this explains, it does not stand in the way */
      setTimeout(function(){ opened(after); $('.x', after).focus({ preventScroll: true }); }, 60);
    });
  });

  /* The number of downloads, the current version and the real sizes, read once. If nothing answers, the page stays as written. */
  if (here && window.fetch && after) {
    fetch('/_stats/public', { cache: 'no-store' }).then(function(r){ return r.ok ? r.json() : null; }).then(function(data){
      var kubo = data && data.apps && data.apps.kubo, lang = FR ? 'fr-FR' : 'en-US';
      if (!kubo) return;
      if (kubo.version) $$('.get [data-version]').forEach(function(n){ n.textContent = String(kubo.version).replace(/^v/, ''); });
      if (kubo.downloads) { $('[data-dl-total-n]').textContent = kubo.downloads.toLocaleString(lang); $('[data-dl-total]').hidden = false; }
      (kubo.files || []).forEach(function(f){
        var a = f.size && $('.get a[href="' + new URL(f.link, location.href).pathname + '"] .size');
        if (a) a.textContent = (f.size / 1048576).toLocaleString(lang, { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + (FR ? ' Mo' : ' MB');
      });
    }).catch(function(){ /* a bonus, never a reason for the page to fail */ });
  }

  /* Clicks to GitHub and to Gemmie, counted with a beacon so that nothing is delayed. Downloads are counted by /download/ itself. */
  if (here && navigator.sendBeacon) {
    on(document, 'click', function(e){
      var a = e.target.closest('a[href^="http"]'), host = a && new URL(a.href).hostname;
      var what = host === 'github.com' ? 'github' : host === 'gemmi-e.com' ? 'portfolio' : null;
      if (what) navigator.sendBeacon('/api/count', new Blob([JSON.stringify({ what: what })], { type: 'application/json' }));
    }, true);
  }
})();
