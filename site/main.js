/* Enormeer site runtime: sticky nav, latest GitHub APK fetcher, screen switcher & lyrics demo. */
(function () {
  var nav = document.getElementById('nav');
  if (nav) {
    var onScroll = function () { nav.classList.toggle('is-scrolled', scrollY > 18); };
    addEventListener('scroll', onScroll, { passive: true });
    onScroll();
  }

  // Populate all Download APK links from GitHub releases/latest.
  var REPO = 'Zyd93/enormeer-ytm-rs';
  var dlLinks = document.querySelectorAll('[data-dl]');
  var dlMetas = document.querySelectorAll('[data-dl-meta]');
  if (dlLinks.length) {
    fetch('https://api.github.com/repos/' + REPO + '/releases/latest')
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (rel) {
        if (!rel || !rel.assets) return;
        var apk = rel.assets.find(function (a) { return /\.apk$/i.test(a.name); });
        if (!apk) return;
        dlLinks.forEach(function (a) { a.href = apk.browser_download_url; });
        var mb = (apk.size / (1024 * 1024)).toFixed(1) + ' MB';
        var ver = rel.tag_name || rel.name || 'Latest';
        dlMetas.forEach(function (el) {
          el.textContent = ver + ' · ' + mb + ' · Universal Android APK (arm64-v8a & x86_64)';
        });
      })
      .catch(function () {});
  }

  // Interactive Every Screen showcase.
  var SCREENS = {
    phone: {
      badge: 'Portrait & gesture-first',
      title: 'Edge-to-edge on Android phones',
      desc: 'Translucent status and navigation bars, a swipeable mini-player above the bottom tabs, touch-sized sleep timers, Up next reordering, and instant search right above your keyboard.',
      bullets: [
        'Swipeable mini-player & full-bleed Now Playing sheet',
        'Home-screen playback widget & floating lyrics bubble',
        'Microphone song recognition & Quick Settings tile'
      ],
      shots: [{ label: 'Phone overview', src: 'img/phone-showcase.webp', alt: 'Enormeer Android phone showcase' },
              { label: 'Phone home', src: 'img/phone-home.webp', alt: 'Enormeer phone Home screen' },
              { label: 'Synced lyrics', src: 'img/phone-lyrics.webp', alt: 'Enormeer phone synced lyrics' }]
    },
    tablet: {
      badge: 'Collapsible rail & split Now Playing',
      title: 'Tuned for Android tablets & foldables',
      desc: 'Wide layouts keep a collapsible navigation rail alongside the browse grid, while landscape Now Playing pairs large album artwork side-by-side with live lyrics or your Up next queue.',
      bullets: [
        'Reactive sidebar rail folds seamlessly under 900 pt',
        'Side-by-side album artwork and Lyrics / Queue tabs',
        'Touch-enlarged menu rows and inline controls'
      ],
      shots: [{ label: 'Now Playing split', src: 'img/tablet.webp', alt: 'Enormeer landscape tablet Now Playing view' },
              { label: 'Tablet Home', src: 'img/tablet-home.webp', alt: 'Enormeer tablet Home shelves' }]
    },
    tv: {
      badge: '10-foot UI & D-pad focus rings',
      title: 'Built for Android TV & Google TV',
      desc: 'Comfortable couch typography, overscan-safe margins, unmistakable high-contrast D-pad focus rings that scroll active shelves into view, and a clean Leanback launcher banner.',
      bullets: [
        'Crisp 10-foot UI scale with D-pad remote focus rings',
        'Overscan-safe padding on every shelf, bar & queue row',
        'Dedicated 320x180 Android TV launcher banner'
      ],
      shots: [{ label: 'TV Home', src: 'img/tv.webp', alt: 'Enormeer Android TV Home view' },
              { label: 'TV Now Playing', src: 'img/tv-np.webp', alt: 'Enormeer Android TV Now Playing' }]
    },
    car: {
      badge: 'Android Auto & wide dashboards',
      title: 'Safe, legible playback on car screens',
      desc: 'Supports Android Auto browsing for Up next, Downloads, and On this phone, plus a full landscape interface for wide automotive Android head units.',
      bullets: [
        'Android Auto media tree for Up next, Downloads & Local',
        'Ultra-wide dashboard browse & Now Playing split view',
        'Automatic resume when reconnecting to car Bluetooth'
      ],
      shots: [{ label: 'Car Now Playing', src: 'img/car.webp', alt: 'Enormeer on a wide car display Now Playing' },
              { label: 'Car Home', src: 'img/car-home.webp', alt: 'Enormeer on a wide car display Home shelves' }]
    }
  };

  var screenTabs = document.querySelectorAll('.screens__tabs [data-screen]');
  var screenImg = document.getElementById('screen-img');
  var screenBadge = document.getElementById('screen-badge');
  var screenTitle = document.getElementById('screen-title');
  var screenDesc = document.getElementById('screen-desc');
  var screenBullets = document.getElementById('screen-bullets');
  var screenAlts = document.getElementById('screen-alts');

  function setScreenShot(shot) {
    if (!screenImg || !shot) return;
    screenImg.src = shot.src;
    screenImg.alt = shot.alt;
  }

  function selectScreen(key) {
    var data = SCREENS[key];
    if (!data) return;
    screenTabs.forEach(function (btn) {
      btn.setAttribute('aria-selected', String(btn.dataset.screen === key));
    });
    if (screenBadge) screenBadge.textContent = data.badge;
    if (screenTitle) screenTitle.textContent = data.title;
    if (screenDesc) screenDesc.textContent = data.desc;
    if (screenBullets) {
      screenBullets.innerHTML = data.bullets.map(function (b) { return '<li>' + b + '</li>'; }).join('');
    }
    setScreenShot(data.shots[0]);
    if (screenAlts) {
      screenAlts.innerHTML = '';
      if (data.shots.length > 1) {
        screenAlts.hidden = false;
        data.shots.forEach(function (shot, idx) {
          var b = document.createElement('button');
          b.type = 'button';
          b.textContent = shot.label;
          b.setAttribute('aria-pressed', String(idx === 0));
          b.addEventListener('click', function () {
            screenAlts.querySelectorAll('button').forEach(function (x) { x.setAttribute('aria-pressed', 'false'); });
            b.setAttribute('aria-pressed', 'true');
            setScreenShot(shot);
          });
          screenAlts.appendChild(b);
        });
      } else {
        screenAlts.hidden = true;
      }
    }
  }

  screenTabs.forEach(function (btn) {
    btn.addEventListener('click', function () { selectScreen(btn.dataset.screen); });
  });
  if (screenTabs.length) selectScreen('phone');

  // Interactive Synced Lyrics & Floating Bubble demo.
  var lines = document.querySelectorAll('.lyr-line');
  var bubbleBox = document.getElementById('floating-bubble');
  var bubbleText = document.getElementById('bubble-text');
  var playBtn = document.getElementById('lyr-play');
  var bubbleBtn = document.getElementById('lyr-bubble');
  var activeIdx = 1;
  var playing = !matchMedia('(prefers-reduced-motion: reduce)').matches;

  function renderLyric() {
    lines.forEach(function (el, idx) { el.classList.toggle('is-active', idx === activeIdx); });
    if (bubbleText && lines[activeIdx]) bubbleText.textContent = lines[activeIdx].textContent;
  }
  renderLyric();

  if (playBtn) {
    playBtn.setAttribute('aria-pressed', String(playing));
    playBtn.textContent = playing ? 'Playing' : 'Paused';
    playBtn.addEventListener('click', function () {
      playing = !playing;
      playBtn.setAttribute('aria-pressed', String(playing));
      playBtn.textContent = playing ? 'Playing' : 'Paused';
    });
  }
  if (bubbleBtn && bubbleBox) {
    bubbleBtn.addEventListener('click', function () {
      var show = bubbleBtn.getAttribute('aria-pressed') !== 'true';
      bubbleBtn.setAttribute('aria-pressed', String(show));
      bubbleBox.hidden = !show;
    });
  }
  lines.forEach(function (el, idx) {
    el.style.cursor = 'pointer';
    el.addEventListener('click', function () { activeIdx = idx; renderLyric(); });
  });
  setInterval(function () {
    if (!playing || !lines.length) return;
    activeIdx = (activeIdx + 1) % lines.length;
    renderLyric();
  }, 2400);
})();
