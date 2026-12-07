/* Applies the saved theme before first paint (no light/dark flash) and keeps Swagger UI's own
   dark-mode toggle from overriding the user's choice. Loaded inline in <head>. */
(function () {
  var root = document.documentElement;
  var VALID = { light: 1, dark: 1, system: 1 };
  var pref = 'system';
  try {
    var fromUrl = new URLSearchParams(location.search).get('theme');
    var saved = localStorage.getItem('fx-theme');
    if (VALID[fromUrl]) pref = fromUrl;
    else if (VALID[saved]) pref = saved;
  } catch (e) { /* storage blocked: fall back to system */ }

  var media = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;
  var dark = pref === 'dark' || (pref === 'system' && !!(media && media.matches));

  root.classList.add('fx');
  root.classList.toggle('dark-mode', dark);
  root.setAttribute('data-fx-theme', pref);
  window.__fxTheme = { pref: pref, dark: dark, media: media };

  new MutationObserver(function () {
    var want = window.__fxTheme.dark;
    if (root.classList.contains('dark-mode') !== want) root.classList.toggle('dark-mode', want);
  }).observe(root, { attributes: true, attributeFilter: ['class'] });
})();
