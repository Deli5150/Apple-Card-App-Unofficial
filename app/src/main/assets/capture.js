// Injected into https://card.apple.com only (never into Apple's sign-in frame).
// It copies the JSON responses the page already receives from Apple's servicing API to the app,
// and hands over the CSV produced by "Export Transactions". It never reads form fields.
(function () {
  if (window.__appleCardBridgeInstalled) return;
  window.__appleCardBridgeInstalled = true;
  var bridge = window.AppleCardBridge;
  if (!bridge) return;

  function send(obj) {
    try { bridge.postMessage(JSON.stringify(obj)); } catch (e) {}
  }
  function interesting(url) {
    try {
      var u = new URL(url, location.href);
      return /(^|\.)apple\.com$/.test(u.hostname) && !/idmsa|appleauth|\.js$|\.css$/.test(u.href);
    } catch (e) { return false; }
  }
  function maybeJson(url, contentType, text) {
    if (!text || text.length < 2) return;
    var c = text.charAt(0);
    if ((contentType && contentType.indexOf('json') >= 0) || c === '{' || c === '[') {
      send({ kind: 'json', url: String(url), body: text });
    }
  }

  // fetch
  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function (input, init) {
      var url = typeof input === 'string' ? input : (input && input.url) || '';
      return origFetch.apply(this, arguments).then(function (res) {
        if (interesting(url)) {
          try {
            var ct = res.headers.get('content-type') || '';
            res.clone().text().then(function (t) { maybeJson(res.url || url, ct, t); }).catch(function () {});
          } catch (e) {}
        }
        return res;
      });
    };
  }

  // XMLHttpRequest
  var origOpen = XMLHttpRequest.prototype.open;
  var origSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function (method, url) {
    this.__acUrl = url;
    return origOpen.apply(this, arguments);
  };
  XMLHttpRequest.prototype.send = function () {
    var xhr = this;
    if (interesting(xhr.__acUrl)) {
      xhr.addEventListener('load', function () {
        try {
          if (xhr.responseType === '' || xhr.responseType === 'text') {
            maybeJson(xhr.responseURL || xhr.__acUrl, xhr.getResponseHeader('content-type'), xhr.responseText);
          } else if (xhr.responseType === 'json' && xhr.response) {
            send({ kind: 'json', url: String(xhr.responseURL || xhr.__acUrl), body: JSON.stringify(xhr.response) });
          }
        } catch (e) {}
      });
    }
    return origSend.apply(this, arguments);
  };

  // "Export Transactions" downloads: keep track of blobs and catch the download click.
  var blobs = {};
  var origCreate = URL.createObjectURL;
  URL.createObjectURL = function (obj) {
    var u = origCreate.apply(this, arguments);
    try { if (obj instanceof Blob) blobs[u] = obj; } catch (e) {}
    return u;
  };
  function handleDownload(a) {
    var href = a.href || '';
    var name = a.download || '';
    var isCsv = /\.csv$/i.test(name) || /csv/i.test(href.slice(0, 40));
    if (href.indexOf('blob:') === 0 && blobs[href]) {
      var b = blobs[href];
      if (isCsv || /csv|text/i.test(b.type || '')) {
        b.text().then(function (t) { send({ kind: 'csv', name: name, body: t }); });
        return true;
      }
    } else if (href.indexOf('data:text/csv') === 0) {
      var comma = href.indexOf(',');
      var data = href.slice(comma + 1);
      var text = href.slice(0, comma).indexOf('base64') >= 0 ? atob(data) : decodeURIComponent(data);
      send({ kind: 'csv', name: name, body: text });
      return true;
    }
    return false;
  }
  var origClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.hasAttribute('download') && handleDownload(this)) return;
    return origClick.apply(this, arguments);
  };
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
    if (a && handleDownload(a)) e.preventDefault();
  }, true);

  // The landing page's main panel doesn't paint in Android WebView, leaving only a small
  // "Sign In" button in the corner. Open Apple's sign-in form for the user, once per page load.
  var tries = 0;
  var opener = setInterval(function () {
    if (++tries > 60) return clearInterval(opener); // ~18s
    if (document.querySelector('iframe[src*="idmsa.apple.com"]')) { clearInterval(opener); send({ kind: 'signin-shown' }); return; }
    var btns = document.querySelectorAll('ui-button, button, [role=button]');
    for (var i = 0; i < btns.length; i++) {
      if (/^\s*sign in\s*$/i.test(btns[i].textContent || '') && btns[i].offsetWidth > 0) {
        clearInterval(opener);
        btns[i].click();
        send({ kind: 'signin-opened' });
        return;
      }
    }
  }, 300);

  send({ kind: 'ready', url: location.href });
})();
