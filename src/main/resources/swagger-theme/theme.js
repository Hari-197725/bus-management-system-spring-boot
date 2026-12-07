/* =============================================================================================
   Swagger UI enhancements: header with search, theme switch, auth-token reminder and toasts.
   Runs after swagger-initializer.js; waits for window.ui and the loaded spec.
   ============================================================================================= */
(function () {
  'use strict';

  var root = document.documentElement;
  var STORAGE_THEME = 'fx-theme';
  var SESSION_HINT = 'fx-auth-hint-shown';
  var METHODS = ['get', 'put', 'post', 'delete', 'options', 'head', 'patch', 'trace'];
  var SOON_MS = 5 * 60 * 1000;
  var MAX_RESULTS = 8;
  var reduceMotion = !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
  var isMac = /Mac|iPhone|iPad/i.test(navigator.platform || navigator.userAgent);

  var state = {
    ui: null,
    spec: null,
    ops: [],
    query: '',
    results: [],
    active: -1,
    auth: { state: 'none' },
    authKey: null,
    shown: {}
  };
  var refs = {};

  // ---------------------------------------------------------------------------------------------
  // Small helpers
  // ---------------------------------------------------------------------------------------------
  var ICONS = {
    bus: '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="4" y="3" width="16" height="14" rx="3"/><path d="M4 11h16M8 21v-2M16 21v-2"/><circle cx="8" cy="14" r="0.6" fill="currentColor"/><circle cx="16" cy="14" r="0.6" fill="currentColor"/></svg>',
    search: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>',
    close: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18"/></svg>',
    sun: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>',
    system: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="4" width="18" height="12" rx="2.5"/><path d="M8 20h8M12 16v4"/></svg>',
    moon: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 14.5A8.5 8.5 0 1 1 9.5 4a7 7 0 0 0 10.5 10.5Z"/></svg>',
    key: '<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="8" cy="15" r="4"/><path d="m10.8 12.2 8.7-8.7M17 6l2 2M14.5 8.5l2 2"/></svg>',
    clock: '<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg>',
    check: '<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m5 12 5 5L20 7"/></svg>',
    lock: '<svg viewBox="0 0 24 24" width="13" height="13" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><rect x="5" y="11" width="14" height="10" rx="2.5"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/></svg>'
  };

  function h(tag, attrs, children) {
    var node = document.createElement(tag);
    if (attrs) {
      Object.keys(attrs).forEach(function (k) {
        var v = attrs[k];
        if (v == null || v === false) return;
        if (k === 'class') node.className = v;
        else if (k === 'text') node.textContent = v;
        else if (k === 'icon') node.innerHTML = ICONS[v]; // static, trusted markup only
        else if (k.indexOf('on') === 0) node.addEventListener(k.slice(2), v);
        else node.setAttribute(k, v === true ? '' : v);
      });
    }
    (children || []).forEach(function (c) {
      if (c != null) node.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
    });
    return node;
  }

  function storageGet(store, key) {
    try { return window[store].getItem(key); } catch (e) { return null; }
  }
  function storageSet(store, key, value) {
    try { window[store].setItem(key, value); } catch (e) { /* storage unavailable */ }
  }

  function debounce(fn, ms) {
    var t;
    return function () {
      var args = arguments;
      clearTimeout(t);
      t = setTimeout(function () { fn.apply(null, args); }, ms);
    };
  }

  function isTypingTarget(t) {
    return t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable);
  }

  function formatLeft(ms) {
    var s = Math.max(0, Math.round(ms / 1000));
    if (s < 60) return s + 's';
    var m = Math.floor(s / 60);
    if (m < 60) return m + 'm';
    return Math.floor(m / 60) + 'h ' + (m % 60) + 'm';
  }

  // ---------------------------------------------------------------------------------------------
  // Header
  // ---------------------------------------------------------------------------------------------
  function buildHeader() {
    refs.title = h('span', { class: 'fx-brand__title', text: 'API Docs' });
    refs.sub = h('span', { class: 'fx-brand__sub', text: 'Loading…' });
    var brand = h('button', {
      class: 'fx-brand', type: 'button', title: 'Back to top', 'aria-label': 'Back to top',
      onclick: function () { window.scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' }); }
    }, [h('span', { class: 'fx-brand__logo', icon: 'bus' }), h('span', { class: 'fx-brand__text' }, [refs.title, refs.sub])]);

    refs.input = h('input', {
      class: 'fx-search__input', type: 'search', placeholder: 'Search endpoints, paths, tags…',
      'aria-label': 'Search endpoints', autocomplete: 'off', spellcheck: 'false',
      role: 'combobox', 'aria-expanded': 'false', 'aria-controls': 'fx-results', 'aria-autocomplete': 'list'
    });
    refs.count = h('span', { class: 'fx-chip fx-chip--count', 'aria-live': 'polite', hidden: true });
    refs.clear = h('button', { class: 'fx-icon-btn', type: 'button', 'aria-label': 'Clear search', icon: 'close', hidden: true });
    refs.kbd = h('span', { class: 'fx-chip fx-kbd', text: isMac ? '⌘K' : 'Ctrl K', 'aria-hidden': 'true' });
    refs.panel = h('div', { class: 'fx-panel', id: 'fx-results', role: 'listbox', hidden: true });
    var search = h('div', { class: 'fx-search', role: 'search' }, [
      h('span', { class: 'fx-search__icon', icon: 'search' }),
      refs.input,
      h('div', { class: 'fx-search__right' }, [refs.count, refs.clear, refs.kbd]),
      refs.panel
    ]);

    refs.authLabel = h('span', { class: 'fx-auth__label', text: 'Not authorized' });
    refs.auth = h('button', {
      class: 'fx-auth', type: 'button', 'data-state': 'none', title: 'Authorize with a Firebase ID token',
      onclick: openAuthorize
    }, [h('span', { class: 'fx-dot', 'aria-hidden': 'true' }), refs.authLabel]);

    refs.themeThumb = h('span', { class: 'fx-theme__thumb', 'aria-hidden': 'true' });
    refs.themeButtons = ['light', 'system', 'dark'].map(function (pref) {
      var label = pref === 'system' ? 'System theme' : pref.charAt(0).toUpperCase() + pref.slice(1) + ' theme';
      return h('button', {
        type: 'button', 'data-pref': pref, title: label, 'aria-label': label,
        icon: pref === 'light' ? 'sun' : pref === 'dark' ? 'moon' : 'system',
        onclick: function (e) {
          var r = e.currentTarget.getBoundingClientRect();
          setTheme(pref, { x: r.left + r.width / 2, y: r.top + r.height / 2 });
        }
      });
    });
    var theme = h('div', { class: 'fx-theme', role: 'group', 'aria-label': 'Color theme' },
      [refs.themeThumb].concat(refs.themeButtons));

    refs.header = h('header', { class: 'fx-header' }, [
      h('div', { class: 'fx-header__inner' }, [brand, search, h('span', { class: 'fx-spacer' }), refs.auth, theme])
    ]);
    var mount = document.getElementById('swagger-ui');
    document.body.insertBefore(refs.header, mount || document.body.firstChild);

    refs.toasts = h('div', { class: 'fx-toasts', 'aria-live': 'polite' });
    document.body.appendChild(refs.toasts);

    window.addEventListener('scroll', function () {
      refs.header.classList.toggle('is-scrolled', window.scrollY > 4);
    }, { passive: true });

    syncThemeControl();
    wireSearch();
  }

  // ---------------------------------------------------------------------------------------------
  // Theme
  // ---------------------------------------------------------------------------------------------
  function themeState() {
    if (!window.__fxTheme) {
      window.__fxTheme = { pref: 'system', dark: root.classList.contains('dark-mode'),
        media: window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null };
    }
    return window.__fxTheme;
  }

  function setTheme(pref, origin) {
    var t = themeState();
    if (origin) storageSet('localStorage', STORAGE_THEME, pref);
    t.pref = pref;
    var dark = pref === 'dark' || (pref === 'system' && !!(t.media && t.media.matches));
    var apply = function () {
      t.dark = dark;
      root.classList.toggle('dark-mode', dark);
      root.setAttribute('data-fx-theme', pref);
      syncThemeControl();
    };
    if (dark === root.classList.contains('dark-mode') || reduceMotion) { apply(); return; }
    if (document.startViewTransition && origin) {
      root.style.setProperty('--fx-vt-x', origin.x + 'px');
      root.style.setProperty('--fx-vt-y', origin.y + 'px');
      document.startViewTransition(apply);
    } else {
      root.classList.add('fx-theming');
      apply();
      setTimeout(function () { root.classList.remove('fx-theming'); }, 800);
    }
  }

  function syncThemeControl() {
    if (!refs.themeButtons) return;
    var pref = themeState().pref;
    refs.themeButtons.forEach(function (b, i) {
      var on = b.getAttribute('data-pref') === pref;
      b.setAttribute('aria-pressed', on ? 'true' : 'false');
      if (on) refs.themeThumb.style.setProperty('--fx-theme-i', i);
    });
  }

  function watchSystemTheme() {
    var media = themeState().media;
    if (!media) return;
    var onChange = function () { if (themeState().pref === 'system') setTheme('system', null); };
    if (media.addEventListener) media.addEventListener('change', onChange);
    else if (media.addListener) media.addListener(onChange);
  }

  // ---------------------------------------------------------------------------------------------
  // Spec index
  // ---------------------------------------------------------------------------------------------
  function isSecured(op, spec) {
    var sec = op.security !== undefined ? op.security : spec.security;
    if (!Array.isArray(sec) || sec.length === 0) return false;
    // An empty requirement object ({}) means auth is optional.
    return !sec.some(function (req) { return req && Object.keys(req).length === 0; });
  }

  function buildIndex(spec) {
    var ops = [];
    Object.keys(spec.paths || {}).forEach(function (path) {
      var item = spec.paths[path] || {};
      METHODS.forEach(function (method) {
        var op = item[method];
        if (!op) return;
        var tags = op.tags && op.tags.length ? op.tags : ['default'];
        var summary = op.summary || '';
        ops.push({
          key: method + ' ' + path,
          method: method,
          path: path,
          summary: summary,
          tags: tags,
          operationId: op.operationId,
          secured: isSecured(op, spec),
          hay: (method + ' ' + path + ' ' + summary + ' ' + tags.join(' ') + ' ' + (op.operationId || '') + ' ' +
                (op.description || '')).toLowerCase()
        });
      });
    });
    return ops;
  }

  function opFromElement(block) {
    if (!block) return null;
    var method = null;
    for (var i = 0; i < METHODS.length; i++) {
      if (block.classList.contains('opblock-' + METHODS[i])) { method = METHODS[i]; break; }
    }
    var pathEl = block.querySelector('.opblock-summary-path');
    if (!method || !pathEl) return null;
    var path = (pathEl.getAttribute('data-path') || pathEl.textContent || '').replace(/​/g, '').trim();
    var key = method + ' ' + path;
    for (var j = 0; j < state.ops.length; j++) if (state.ops[j].key === key) return state.ops[j];
    return { key: key, method: method, path: path, secured: true };
  }

  // ---------------------------------------------------------------------------------------------
  // Search
  // ---------------------------------------------------------------------------------------------
  function tokensOf(q) { return q.toLowerCase().split(/\s+/).filter(Boolean); }

  function search(q) {
    var tokens = tokensOf(q);
    if (!tokens.length) return [];
    return state.ops
      .filter(function (o) { return tokens.every(function (t) { return o.hay.indexOf(t) !== -1; }); })
      .map(function (o) {
        var score = 0;
        tokens.forEach(function (t) {
          if (o.method === t) score += 5;
          if (o.path.toLowerCase().indexOf(t) !== -1) score += 3;
          if (o.summary.toLowerCase().indexOf(t) !== -1) score += 2;
          if (o.tags.join(' ').toLowerCase().indexOf(t) !== -1) score += 1;
        });
        return { op: o, score: score };
      })
      .sort(function (a, b) { return b.score - a.score || a.op.path.localeCompare(b.op.path); })
      .map(function (r) { return r.op; });
  }

  function highlight(text, tokens) {
    var frag = document.createDocumentFragment();
    if (!tokens.length || !text) { frag.appendChild(document.createTextNode(text || '')); return frag; }
    var re = new RegExp('(' + tokens.map(function (t) { return t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }).join('|') + ')', 'gi');
    var last = 0;
    text.replace(re, function (m, _g, idx) {
      if (idx > last) frag.appendChild(document.createTextNode(text.slice(last, idx)));
      frag.appendChild(h('mark', { text: m }));
      last = idx + m.length;
      return m;
    });
    if (last < text.length) frag.appendChild(document.createTextNode(text.slice(last)));
    return frag;
  }

  function wireSearch() {
    var run = debounce(function () { setQuery(refs.input.value, true); }, 90);
    refs.input.addEventListener('input', run);
    refs.input.addEventListener('focus', function () { if (state.query) openPanel(); });
    refs.input.addEventListener('blur', function () { setTimeout(closePanel, 120); });
    refs.input.addEventListener('keydown', function (e) {
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        if (!state.results.length) return;
        openPanel();
        var n = Math.min(state.results.length, MAX_RESULTS);
        state.active = (state.active + (e.key === 'ArrowDown' ? 1 : -1) + n) % n;
        renderPanel();
      } else if (e.key === 'Enter') {
        e.preventDefault();
        var target = state.results[state.active >= 0 ? state.active : 0];
        if (target) jumpTo(target);
      } else if (e.key === 'Escape') {
        if (refs.input.value) { refs.input.value = ''; setQuery('', true); }
        else refs.input.blur();
      }
    });
    refs.clear.addEventListener('click', function () {
      refs.input.value = '';
      setQuery('', true);
      refs.input.focus();
    });
    refs.panel.addEventListener('mousedown', function (e) { e.preventDefault(); }); // keep focus on input

    document.addEventListener('keydown', function (e) {
      var k = (e.key || '').toLowerCase();
      if ((k === 'k' && (e.metaKey || e.ctrlKey)) || (e.key === '/' && !isTypingTarget(e.target))) {
        e.preventDefault();
        refs.input.focus();
        refs.input.select();
      }
    });
  }

  function setQuery(q, animate) {
    state.query = q.trim();
    state.results = state.ops.length ? search(state.query) : [];
    state.active = state.results.length ? 0 : -1;
    var has = !!state.query;
    refs.clear.hidden = !has;
    refs.kbd.hidden = has;
    refs.count.hidden = !has;
    if (has) refs.count.textContent = state.results.length + ' / ' + state.ops.length;
    renderPanel();
    if (has && document.activeElement === refs.input) openPanel(); else if (!has) closePanel();
    applyFilter(animate);
  }

  function openPanel() {
    if (!state.query) return;
    refs.panel.hidden = false;
    refs.input.setAttribute('aria-expanded', 'true');
  }
  function closePanel() {
    refs.panel.hidden = true;
    refs.input.setAttribute('aria-expanded', 'false');
  }

  function renderPanel() {
    var panel = refs.panel;
    panel.textContent = '';
    if (!state.query) return;
    var tokens = tokensOf(state.query);
    if (!state.results.length) {
      panel.appendChild(h('div', { class: 'fx-empty' }, [
        'No endpoints match ', h('strong', { text: '“' + state.query + '”' }), '.', h('br'),
        'Try a path like ', h('strong', { text: '/bus' }), ' or a method like ', h('strong', { text: 'POST' }), '.'
      ]));
      return;
    }
    state.results.slice(0, MAX_RESULTS).forEach(function (op, i) {
      var item = h('div', {
        class: 'fx-result', role: 'option', id: 'fx-opt-' + i, 'aria-selected': i === state.active ? 'true' : 'false',
        onclick: function () { jumpTo(op); },
        onmousemove: function () { if (state.active !== i) { state.active = i; renderPanel(); } }
      }, [
        h('span', { class: 'fx-method fx-method--' + op.method, text: op.method }),
        h('span', { class: 'fx-result__main' }, [
          h('span', { class: 'fx-result__path' }, [highlight(op.path, tokens)]),
          h('span', { class: 'fx-result__meta' }, [highlight((op.summary ? op.summary + ' · ' : '') + op.tags.join(', '), tokens)])
        ]),
        op.secured ? h('span', { class: 'fx-result__lock', icon: 'lock', title: 'Needs a token' }) : null
      ]);
      panel.appendChild(item);
    });
    if (state.active >= 0) refs.input.setAttribute('aria-activedescendant', 'fx-opt-' + state.active);
    var more = state.results.length - MAX_RESULTS;
    panel.appendChild(h('div', { class: 'fx-panel__hint' }, [
      more > 0 ? h('span', { text: '+' + more + ' more shown on the page' }) : null,
      h('span', { text: '↑↓ navigate · Enter open · Esc clear' })
    ]));
  }

  var applyScheduled = false;
  function scheduleFilter() {
    if (applyScheduled || !state.query) return;
    applyScheduled = true;
    requestAnimationFrame(function () { applyScheduled = false; applyFilter(false); });
  }

  function applyFilter(animate) {
    var ui = state.ui;
    var searching = !!state.query;
    var matches = null;
    if (searching) {
      matches = {};
      var tags = {};
      state.results.forEach(function (o) { matches[o.key] = true; o.tags.forEach(function (t) { tags[t] = true; }); });
      if (ui && ui.layoutActions && ui.layoutSelectors) {
        Object.keys(tags).forEach(function (t) {
          if (!ui.layoutSelectors.isShown(['operations-tag', t], true)) ui.layoutActions.show(['operations-tag', t], true);
        });
      }
    }
    if (searching) root.setAttribute('data-fx-searching', ''); else root.removeAttribute('data-fx-searching');

    var visible = 0;
    document.querySelectorAll('.swagger-ui .opblock').forEach(function (block) {
      var op = opFromElement(block);
      var hide = searching && !(op && matches[op.key]);
      toggleHidden(block, hide);
      if (!hide && animate && searching && !reduceMotion) {
        block.style.setProperty('--fx-i', Math.min(visible, 14));
        block.removeAttribute('data-fx-pop');
        void block.offsetWidth; // restart the animation
        block.setAttribute('data-fx-pop', '');
      }
      if (!hide) visible++;
    });
    document.querySelectorAll('.swagger-ui .opblock-tag-section').forEach(function (section) {
      var hasVisible = !!section.querySelector('.opblock:not([data-fx-hidden])');
      toggleHidden(section, searching && !hasVisible);
    });
  }

  function toggleHidden(node, hide) {
    if (hide) node.setAttribute('data-fx-hidden', '');
    else node.removeAttribute('data-fx-hidden');
  }

  function findBlock(op) {
    var blocks = document.querySelectorAll('.swagger-ui .opblock.opblock-' + op.method);
    for (var i = 0; i < blocks.length; i++) {
      var o = opFromElement(blocks[i]);
      if (o && o.key === op.key) return blocks[i];
    }
    return null;
  }

  function jumpTo(op) {
    var ui = state.ui;
    closePanel();
    refs.input.blur();
    var tag = op.tags[0];
    if (ui && ui.layoutActions) {
      ui.layoutActions.show(['operations-tag', tag], true);
      if (op.operationId) ui.layoutActions.show(['operations', tag, op.operationId], true);
    }
    var tries = 0;
    (function scrollWhenReady() {
      var block = findBlock(op);
      if (!block && tries++ < 30) { requestAnimationFrame(scrollWhenReady); return; }
      if (!block) return;
      if (!block.classList.contains('is-open')) {
        var control = block.querySelector('.opblock-summary-control') || block.querySelector('.opblock-summary');
        if (control) control.click();
      }
      block.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' });
      block.removeAttribute('data-fx-flash');
      void block.offsetWidth;
      block.setAttribute('data-fx-flash', '');
      setTimeout(function () { block.removeAttribute('data-fx-flash'); }, 1500);
    })();
  }

  // ---------------------------------------------------------------------------------------------
  // Toasts
  // ---------------------------------------------------------------------------------------------
  function toast(opts) {
    if (opts.id) {
      var existing = refs.toasts.querySelector('[data-id="' + opts.id + '"]');
      if (existing) existing.remove();
    }
    var node;
    var close = function () {
      if (!node || node.classList.contains('is-leaving')) return;
      node.classList.add('is-leaving');
      setTimeout(function () { node.remove(); }, reduceMotion ? 0 : 280);
    };
    var text = (opts.text || []).map(function (part) {
      return typeof part === 'string' ? document.createTextNode(part) : h('code', { text: part.code });
    });
    var actions = (opts.actions || []).map(function (a) {
      return h('button', {
        type: 'button', class: a.primary ? 'is-primary' : null, text: a.label,
        onclick: function () { close(); a.run(); }
      });
    });
    node = h('div', { class: 'fx-toast', 'data-tone': opts.tone || 'info', 'data-id': opts.id || null, role: 'status' }, [
      h('span', { class: 'fx-toast__icon', icon: opts.icon || 'key' }),
      h('div', { class: 'fx-toast__body' }, [
        h('p', { class: 'fx-toast__title', text: opts.title }),
        h('p', { class: 'fx-toast__text' }, text),
        actions.length ? h('div', { class: 'fx-toast__actions' }, actions) : null
      ]),
      h('button', { type: 'button', class: 'fx-icon-btn fx-toast__close', 'aria-label': 'Dismiss', icon: 'close', onclick: close })
    ]);
    refs.toasts.appendChild(node);
    if (opts.timeout) {
      var timer = setTimeout(close, opts.timeout);
      node.addEventListener('mouseenter', function () { clearTimeout(timer); });
      node.addEventListener('mouseleave', function () { timer = setTimeout(close, 2500); });
    }
    return close;
  }

  function findEndpoint(query) {
    refs.input.value = query;
    setQuery(query, true);
    refs.input.focus();
    openPanel();
  }

  // ---------------------------------------------------------------------------------------------
  // Auth reminder
  // ---------------------------------------------------------------------------------------------
  function readToken() {
    var ui = state.ui;
    if (!ui || !ui.authSelectors || !ui.authSelectors.authorized) return '';
    var authorized = ui.authSelectors.authorized();
    var obj = authorized && authorized.toJS ? authorized.toJS() : null;
    if (!obj) return '';
    var keys = Object.keys(obj);
    for (var i = 0; i < keys.length; i++) {
      var v = obj[keys[i]];
      if (v && v.value) return String(v.value).trim();
    }
    return '';
  }

  function jwtExpiry(token) {
    try {
      var part = token.split('.')[1];
      if (!part) return null;
      var json = atob(part.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(part.length / 4) * 4, '='));
      var exp = JSON.parse(json).exp;
      return typeof exp === 'number' ? exp * 1000 : null;
    } catch (e) {
      return null;
    }
  }

  function classify(token) {
    if (!token) return { state: 'none' };
    if (/^bearer\s/i.test(token)) return { state: 'prefix' };
    var exp = jwtExpiry(token);
    if (!exp) return { state: 'unknown' };
    var left = exp - Date.now();
    if (left <= 0) return { state: 'expired', left: 0 };
    if (left < SOON_MS) return { state: 'soon', left: left };
    return { state: 'ok', left: left };
  }

  function labelFor(a) {
    switch (a.state) {
      case 'ok': return 'Authorized · ' + formatLeft(a.left);
      case 'soon': return 'Expires in ' + formatLeft(a.left);
      case 'expired': return 'Token expired';
      case 'unknown': return 'Authorized';
      case 'prefix': return 'Check token';
      default: return 'Not authorized';
    }
  }

  function openAuthorize() {
    var btn = document.querySelector('.swagger-ui .auth-wrapper .btn.authorize');
    if (!btn) { window.scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' }); return; }
    btn.click();
    setTimeout(function () {
      var input = document.querySelector('.swagger-ui .dialog-ux input[type="text"], .swagger-ui .dialog-ux input');
      if (input) input.focus();
    }, 80);
  }

  var AUTH_ACTIONS = { label: 'Authorize', primary: true, run: openAuthorize };

  function notifyAuth(a, previous) {
    var token = readToken();
    var key = a.state + ':' + token.slice(-16);
    if (state.shown[key]) return;
    state.shown[key] = true;

    if (a.state === 'soon') {
      toast({ id: 'auth', tone: 'warn', icon: 'clock', timeout: 12000, title: 'Token expires in ' + formatLeft(a.left),
        text: ['Get a fresh one with ', { code: 'POST /api/v1/auth/refresh' }, ' and authorize again.'],
        actions: [AUTH_ACTIONS, { label: 'Find refresh', run: function () { findEndpoint('auth refresh'); } }] });
    } else if (a.state === 'expired') {
      toast({ id: 'auth', tone: 'danger', icon: 'clock', title: 'Your token has expired',
        text: ['Protected endpoints will return ', { code: '401' }, '. Refresh it and authorize again.'],
        actions: [AUTH_ACTIONS, { label: 'Find refresh', run: function () { findEndpoint('auth refresh'); } }] });
    } else if (a.state === 'prefix') {
      toast({ id: 'auth', tone: 'warn', icon: 'key', timeout: 14000, title: 'Remove the “Bearer ” prefix',
        text: ['Paste only the token. Swagger adds ', { code: 'Bearer' }, ' for you.'],
        actions: [AUTH_ACTIONS] });
    } else if ((a.state === 'ok' || a.state === 'unknown') && previous && previous !== 'ok' && previous !== 'unknown') {
      toast({ id: 'auth', tone: 'ok', icon: 'check', timeout: 3500, title: 'Authorized',
        text: [a.left ? 'Token valid for ' + formatLeft(a.left) + '.' : 'Token saved for this browser.'] });
    }
  }

  function tickAuth(initial) {
    var a = classify(readToken());
    var previous = state.auth.state;
    state.auth = a;
    root.setAttribute('data-fx-auth', a.state);
    refs.auth.setAttribute('data-state', a.state);
    var label = labelFor(a);
    if (refs.authLabel.textContent !== label) refs.authLabel.textContent = label;
    refs.auth.title = a.state === 'none' ? 'Authorize with a Firebase ID token' : 'Change or remove the token';
    if (!initial && previous !== a.state) notifyAuth(a, previous);
    if (initial && a.state !== 'none') notifyAuth(a, null);
  }

  function maybeShowHint() {
    if (state.auth.state !== 'none' || storageGet('sessionStorage', SESSION_HINT)) return;
    storageSet('sessionStorage', SESSION_HINT, '1');
    toast({ id: 'hint', tone: 'info', icon: 'key', timeout: 14000, title: 'Authorize to try protected endpoints',
      text: ['Paste a Firebase ID token. No token yet? Call ', { code: 'POST /api/v1/auth/login' }, ' first.'],
      actions: [AUTH_ACTIONS, { label: 'Find login', run: function () { findEndpoint('post auth login'); } }] });
  }

  function guardExecute(e) {
    var btn = e.target.closest && e.target.closest('.swagger-ui .btn.execute');
    if (!btn) return;
    var op = opFromElement(btn.closest('.opblock'));
    var s = state.auth.state;
    if (!op || !op.secured || (s !== 'none' && s !== 'expired' && s !== 'prefix')) return;
    var title = s === 'expired' ? 'This request will fail: token expired' :
      s === 'prefix' ? 'Token has a “Bearer ” prefix' : 'This endpoint needs a token';
    toast({ id: 'guard', tone: 'warn', icon: 'lock', timeout: 9000, title: title,
      text: [{ code: op.method.toUpperCase() + ' ' + op.path }, ' requires authorization, so it will likely return 401.'],
      actions: [AUTH_ACTIONS] });
  }

  // ---------------------------------------------------------------------------------------------
  // IDE-style code blocks
  // Swagger's own highlighter is switched off (swagger-ui.properties), so code blocks are plain
  // text. Tokens are painted with the CSS Custom Highlight API, which colours text ranges without
  // touching the DOM React owns; line numbers and the file name are set as attributes for CSS.
  // ---------------------------------------------------------------------------------------------
  var TOKEN_TYPES = ['key', 'string', 'number', 'boolean', 'null', 'punct', 'brace0', 'brace1', 'brace2',
    'command', 'flag', 'url'];
  var MAX_HIGHLIGHT_CHARS = 200000;
  var canHighlight = !!(window.CSS && CSS.highlights && typeof window.Highlight === 'function');
  var highlights = {};
  var codeCache = new WeakMap();
  if (canHighlight) {
    TOKEN_TYPES.forEach(function (t) { highlights[t] = new Highlight(); CSS.highlights.set('fx-' + t, highlights[t]); });
  }

  function tokenizeJson(text) {
    var out = [];
    var depth = 0;
    var re = /("(?:[^"\\]|\\.)*")(\s*:)?|(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)|\b(true|false)\b|\b(null)\b|([{}[\]])|(,)/g;
    var m;
    while ((m = re.exec(text))) {
      if (m[1]) {
        out.push([m.index, m.index + m[1].length, m[2] ? 'key' : 'string']);
        if (m[2]) out.push([re.lastIndex - 1, re.lastIndex, 'punct']);
      } else if (m[3]) out.push([m.index, re.lastIndex, 'number']);
      else if (m[4]) out.push([m.index, re.lastIndex, 'boolean']);
      else if (m[5]) out.push([m.index, re.lastIndex, 'null']);
      else if (m[6]) {
        var opening = m[6] === '{' || m[6] === '[';
        if (!opening) depth = Math.max(0, depth - 1);
        out.push([m.index, re.lastIndex, 'brace' + (depth % 3)]); // bracket pairs coloured by depth
        if (opening) depth++;
      } else if (m[7]) out.push([m.index, re.lastIndex, 'punct']);
    }
    return out;
  }

  function tokenizeShell(text) {
    var out = [];
    var re = /('(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*")|(?<![\w-])(--?[A-Za-z][\w-]*)|\b(curl)\b|(\\)(?=\n|$)/g;
    var m;
    while ((m = re.exec(text))) {
      if (m[1]) out.push([m.index, re.lastIndex, /^['"]https?:\/\//.test(m[1]) ? 'url' : 'string']);
      else if (m[2]) out.push([m.index, re.lastIndex, 'flag']);
      else if (m[3]) out.push([m.index, re.lastIndex, 'command']);
      else if (m[4]) out.push([m.index, re.lastIndex, 'punct']);
    }
    return out;
  }

  /**
   * Response headers: Swagger renders each header as its own block <span class="headerline">
   * (no newlines, and React splits it into several text nodes), so tokenize per header element;
   * fall back to one header per line for plain text.
   */
  function tokenizeHeaders(text, pre) {
    var out = [];
    var line = /^(\s*)([\w-]+)(:)\s*(.*?)\s*$/;
    var segments = [];
    var headerEls = pre ? pre.querySelectorAll('.headerline') : [];
    if (headerEls.length) {
      var startOf = new Map();
      var acc = 0;
      textNodes(pre).forEach(function (n) { startOf.set(n, acc); acc += n.data.length; });
      headerEls.forEach(function (el) {
        var first = textNodes(el)[0];
        if (first && startOf.has(first)) segments.push([startOf.get(first), el.textContent]);
      });
    } else {
      var offset = 0;
      text.split('\n').forEach(function (l) { segments.push([offset, l]); offset += l.length + 1; });
    }
    segments.forEach(function (seg) {
      var m = line.exec(seg[1]);
      if (!m) return;
      var start = seg[0] + m[1].length;
      out.push([start, start + m[2].length, 'key']);
      out.push([start + m[2].length, start + m[2].length + 1, 'punct']);
      if (m[4]) {
        var vStart = seg[0] + seg[1].indexOf(m[4], m[1].length + m[2].length + 1);
        out.push([vStart, vStart + m[4].length, 'string']);
      }
    });
    return out;
  }

  function tokenizeXml(text) {
    var out = [];
    var re = /(<\/?)([\w:.-]+)|\s([\w:.-]+)(=)("[^"]*"|'[^']*')|(\/?>)/g;
    var m;
    while ((m = re.exec(text))) {
      if (m[2]) {
        out.push([m.index, m.index + m[1].length, 'punct']);
        out.push([m.index + m[1].length, re.lastIndex, 'key']);
      } else if (m[3]) {
        var a = re.lastIndex - m[5].length - 1 - m[3].length;
        out.push([a, a + m[3].length, 'flag']);
        out.push([re.lastIndex - m[5].length, re.lastIndex, 'string']);
      } else if (m[6]) out.push([m.index, re.lastIndex, 'punct']);
    }
    return out;
  }

  function detectLanguage(pre, text) {
    if (pre.classList.contains('curl')) return 'shell';
    if (pre.closest('.request-url')) return 'url';
    var t = text.replace(/^\s+/, '');
    if (t.charAt(0) === '{' || t.charAt(0) === '[') return 'json';
    if (t.charAt(0) === '<') return 'xml';
    var lines = t.split('\n').filter(function (l) { return l.trim(); });
    if (lines.length && lines.every(function (l) { return /^\s*[\w-]+:/.test(l); })) return 'headers';
    return 'text';
  }

  function tokenize(lang, text, pre) {
    switch (lang) {
      case 'json': return tokenizeJson(text);
      case 'shell': return tokenizeShell(text);
      case 'headers': return tokenizeHeaders(text, pre);
      case 'xml': return tokenizeXml(text);
      case 'url': return [[0, text.length, 'url']];
      default: return [];
    }
  }

  function fileNameFor(pre, lang) {
    var ext = { json: 'json', xml: 'xml', shell: 'sh', headers: 'http' }[lang] || 'txt';
    if (pre.classList.contains('curl')) return 'request.sh';
    if (pre.closest('.live-responses-table')) return lang === 'headers' ? 'response-headers.http' : 'response.' + ext;
    if (pre.classList.contains('example') || pre.closest('.model-example')) return 'example.' + ext;
    return 'snippet.' + ext;
  }

  function textNodes(root) {
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    var list = [];
    var n;
    while ((n = walker.nextNode())) list.push(n);
    return list;
  }

  /** Converts [start, end, type] text offsets into DOM Ranges over the pre's text nodes. */
  function rangesFor(nodes, tokens) {
    var starts = [];
    var total = 0;
    nodes.forEach(function (n) { starts.push(total); total += n.data.length; });
    var i = 0;
    function at(offset, isEnd) {
      while (i < nodes.length - 1 &&
             (isEnd ? offset > starts[i] + nodes[i].data.length : offset >= starts[i] + nodes[i].data.length)) i++;
      return [nodes[i], Math.min(offset - starts[i], nodes[i].data.length)];
    }
    var out = [];
    tokens.sort(function (a, b) { return a[0] - b[0]; }).forEach(function (t) {
      if (t[1] <= t[0] || t[1] > total) return;
      var a = at(t[0], false);
      var b = at(t[1], true);
      var r = new Range();
      r.setStart(a[0], a[1]);
      r.setEnd(b[0], b[1]);
      out.push([t[2], r]);
    });
    return out;
  }

  function setAttr(node, name, value) {
    if (node.getAttribute(name) !== value) node.setAttribute(name, value);
  }

  function decorateCode() {
    var active = [];
    document.querySelectorAll('.swagger-ui pre.microlight, .swagger-ui .request-url pre').forEach(function (pre) {
      var text = pre.textContent || '';
      var nodes = textNodes(pre);
      var info = codeCache.get(pre);
      if (!info || info.text !== text || info.first !== nodes[0]) {
        var lang = detectLanguage(pre, text);
        info = { text: text, first: nodes[0], ranges: [] };
        if (canHighlight && nodes.length && text.length <= MAX_HIGHLIGHT_CHARS) {
          info.ranges = rangesFor(nodes, tokenize(lang, text, pre));
        }
        var lineCount = text.replace(/\n$/, '').split('\n').length;
        if (lang !== 'url' && lineCount > 1) {
          var numbers = [];
          for (var k = 1; k <= lineCount; k++) numbers.push(k);
          setAttr(pre, 'data-fx-lines', numbers.join('\n'));
        } else {
          pre.removeAttribute('data-fx-lines');
        }
        var frame = pre.closest('.highlight-code') || (pre.classList.contains('curl') ? pre.parentElement : null);
        if (frame) {
          setAttr(frame, 'data-fx-editor', '');
          setAttr(frame, 'data-fx-file', fileNameFor(pre, lang));
        }
        codeCache.set(pre, info);
      }
      active.push(info);
    });
    if (!canHighlight) return;
    TOKEN_TYPES.forEach(function (t) { highlights[t].clear(); });
    active.forEach(function (info) {
      info.ranges.forEach(function (r) { highlights[r[0]].add(r[1]); });
    });
  }

  var codeScheduled = false;
  function scheduleCode() {
    if (codeScheduled) return;
    codeScheduled = true;
    requestAnimationFrame(function () { codeScheduled = false; decorateResponses(); decorateCode(); });
  }

  // ---------------------------------------------------------------------------------------------
  // Documented responses: each row is a card, collapsed by default; tap the card to expand or
  // collapse its example (trailing chevron drawn in CSS).
  // ---------------------------------------------------------------------------------------------
  var expandedExamples = {};
  var INTERACTIVE_IN_CARD = '.model-example, .response-control-media-type, a, button, input, select, textarea, label';

  function responseKey(row) {
    var op = opFromElement(row.closest('.opblock'));
    var status = ((row.querySelector('.response-col_status') || {}).textContent || '').trim().split(/\s/)[0];
    return (op ? op.key : '') + ' ' + status;
  }

  function decorateResponses() {
    document.querySelectorAll('.swagger-ui .opblock .responses-table:not(.live-responses-table) tr.response')
      .forEach(function (row) {
        if (!row.querySelector('.response-col_description .model-example')) {
          ['data-fx-example', 'tabindex', 'aria-expanded', 'role'].forEach(function (a) { row.removeAttribute(a); });
          return;
        }
        var open = !!expandedExamples[responseKey(row)];
        setAttr(row, 'data-fx-example', open ? 'expanded' : 'collapsed');
        setAttr(row, 'aria-expanded', open ? 'true' : 'false');
        setAttr(row, 'tabindex', '0');
        setAttr(row, 'aria-label', (open ? 'Collapse' : 'Expand') + ' example');
        row.removeAttribute('title');
      });
  }

  function toggleResponseCard(row) {
    var key = responseKey(row);
    expandedExamples[key] = !expandedExamples[key];
    decorateResponses();
    scheduleCode();
  }

  function wireResponseCards() {
    document.addEventListener('click', function (e) {
      var row = e.target.closest && e.target.closest('.swagger-ui tr.response[data-fx-example]');
      if (!row || e.target.closest(INTERACTIVE_IN_CARD)) return;
      if (window.getSelection && String(window.getSelection()).length) return; // user is selecting text
      toggleResponseCard(row);
    });
    document.addEventListener('keydown', function (e) {
      if ((e.key === 'Enter' || e.key === ' ') && e.target.matches && e.target.matches('tr.response[data-fx-example]')) {
        e.preventDefault();
        toggleResponseCard(e.target);
      }
    });
  }

  // ---------------------------------------------------------------------------------------------
  // Keyboard shortcuts: T = Try it out, ⌘/Ctrl+Enter = Execute, ? = help
  // ---------------------------------------------------------------------------------------------
  var pointedBlock = null;
  var MOD = isMac ? '⌘' : 'Ctrl ';

  function rememberBlock(e) {
    var block = e.target && e.target.closest && e.target.closest('.swagger-ui .opblock');
    if (block) pointedBlock = block;
  }

  /** The operation the user is working with: the one pointed at/focused, else the open one in view. */
  function activeBlock(allowClosed) {
    if (pointedBlock && pointedBlock.isConnected && (allowClosed || pointedBlock.classList.contains('is-open'))) {
      return pointedBlock;
    }
    var open = Array.prototype.slice.call(document.querySelectorAll('.swagger-ui .opblock.is-open'));
    var mid = window.innerHeight / 2;
    var inView = open.filter(function (b) { var r = b.getBoundingClientRect(); return r.top < mid && r.bottom > 80; });
    return inView[0] || open.filter(function (b) {
      var r = b.getBoundingClientRect(); return r.bottom > 0 && r.top < window.innerHeight;
    })[0] || null;
  }

  function focusFirstField(block) {
    var field = block.querySelector('.parameters input:not([disabled]), .parameters select:not([disabled]), textarea.body-param__text');
    if (field) field.focus({ preventScroll: true });
  }

  function toggleTryItOut() {
    var block = activeBlock(true);
    if (!block) {
      toast({ id: 'kbd', tone: 'info', icon: 'key', timeout: 4000, title: 'Open an endpoint first',
        text: ['Hover or expand an endpoint, then press ', { code: 'T' }, '.'] });
      return;
    }
    var tries = 0;
    (function clickWhenReady() {
      if (!block.classList.contains('is-open')) {
        if (tries === 0) {
          var control = block.querySelector('.opblock-summary-control') || block.querySelector('.opblock-summary');
          if (control) control.click();
        }
        if (tries++ < 30) { requestAnimationFrame(clickWhenReady); }
        return;
      }
      var btn = block.querySelector('.try-out__btn');
      if (!btn) { if (tries++ < 30) requestAnimationFrame(clickWhenReady); return; }
      var entering = !btn.classList.contains('cancel');
      btn.click();
      if (entering) requestAnimationFrame(function () { requestAnimationFrame(function () { focusFirstField(block); }); });
    })();
  }

  function executeActive() {
    var block = activeBlock(false);
    var btn = block && block.querySelector('.btn.execute');
    if (btn) { btn.click(); return true; }
    if (block) {
      toast({ id: 'kbd', tone: 'info', icon: 'key', timeout: 4000, title: 'Press T first',
        text: [{ code: 'T' }, ' turns on Try it out, then ', { code: MOD + '↵' }, ' sends the request.'] });
      return true;
    }
    return false;
  }

  function showShortcuts() {
    toast({ id: 'kbd', tone: 'info', icon: 'key', timeout: 12000, title: 'Keyboard shortcuts',
      text: [{ code: '/' }, ' or ', { code: MOD + 'K' }, ' search  ·  ', { code: 'T' }, ' try it out  ·  ',
        { code: MOD + '↵' }, ' execute  ·  ', { code: 'Esc' }, ' clear search  ·  ', { code: '?' }, ' this help'] });
  }

  function wireShortcuts() {
    root.setAttribute('data-fx-os', isMac ? 'mac' : 'other');
    document.addEventListener('mouseover', rememberBlock, true);
    document.addEventListener('focusin', rememberBlock, true);
    document.addEventListener('keydown', function (e) {
      if (e.defaultPrevented || e.target === refs.input) return;
      if (e.key === 'Enter' && (e.metaKey || e.ctrlKey) && !e.altKey) {
        if (executeActive()) e.preventDefault();
        return;
      }
      if (isTypingTarget(e.target) || e.metaKey || e.ctrlKey || e.altKey) return;
      if (e.key === 't' || e.key === 'T') { e.preventDefault(); toggleTryItOut(); }
      else if (e.key === '?') { e.preventDefault(); showShortcuts(); }
    });
  }

  // ---------------------------------------------------------------------------------------------
  // Boot
  // ---------------------------------------------------------------------------------------------
  function waitForSpec(cb) {
    var started = Date.now();
    (function poll() {
      var ui = window.ui;
      var ready = ui && ui.specSelectors && ui.specSelectors.specJson && ui.specSelectors.specJson().get('paths');
      if (ready) { cb(ui); return; }
      if (Date.now() - started < 30000) setTimeout(poll, 120);
    })();
  }

  function onReady(ui) {
    state.ui = ui;
    state.spec = ui.specSelectors.specJson().toJS();
    state.ops = buildIndex(state.spec);

    var info = state.spec.info || {};
    if (info.title) {
      refs.title.textContent = info.title;
      document.title = info.title + ' · API Docs';
    }
    refs.sub.textContent = (info.version ? 'v' + info.version + ' · ' : '') + state.ops.length + ' endpoints';

    if (state.query) setQuery(state.query, false);

    var mount = document.getElementById('swagger-ui');
    if (mount) {
      new MutationObserver(function () { scheduleFilter(); scheduleCode(); })
        .observe(mount, { childList: true, subtree: true, characterData: true });
    }
    decorateResponses();
    decorateCode();
    wireShortcuts();
    wireResponseCards();

    document.addEventListener('click', guardExecute, true);
    tickAuth(true);
    setInterval(function () { tickAuth(false); }, 1000);
    setTimeout(maybeShowHint, 1400);
  }

  buildHeader();
  watchSystemTheme();
  waitForSpec(onReady);
})();
