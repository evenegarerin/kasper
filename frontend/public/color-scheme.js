(function () {
  var root = document.documentElement;
  var scheme = 'light';
  try {
    var mode = localStorage.getItem('mui-mode') || 'system';
    var prefersDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
    if (mode === 'dark' || (mode === 'system' && prefersDark)) scheme = 'dark';
  } catch (error) {
    scheme = 'light';
  }
  root.setAttribute('data-mui-color-scheme', scheme);
})();
