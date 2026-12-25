// Injected into https://card.apple.com only (never into Apple's sign-in frame).
//  1. Copies the JSON responses the page receives from Apple's servicing API to the app.
//  2. Once you're signed in, asks the same API (with the page's own session) for your statements,
//     savings and a transaction export, so the app gets complete data without you clicking around.
// It never reads form fields or your password.
(function () {
  if (window.__appleCardBridgeInstalled) return;
  window.__appleCardBridgeInstalled = true;
  var bridge = window.AppleCardBridge;
  if (!bridge) return;

  var API = 'https://servicing-api-card.apple.com/ccs/v1/web/';

  function send(obj) {
    try { bridge.postMessage(JSON.stringify(obj)); } catch (e) {}
  }
  function isApi(url) {
    try { return new URL(url, location.href).hostname === 'servicing-api-card.apple.com'; } catch (e) { return false; }
  }
  function maybeJson(url, contentType, text) {
    if (!text || text.length < 2) return;
    var c = text.charAt(0);
    if ((contentType && contentType.indexOf('json') >= 0) || c === '{' || c === '[') {
      send({ kind: 'json', url: String(url), body: text });
      try { learn(String(url), JSON.parse(text)); } catch (e) {}
    }
  }

  // ---- what we learn from the page's own traffic -----------------------------------------
  var state = {
    headers: {},          // X-Session-Id / X-Conversation-Id the page uses
    accountId: null,
    timeZone: null,
    createdDate: null,
    minimumDate: null,
    savingsIds: [],
    syncing: false,
    synced: false,
  };

  function rememberHeaders(h) {
    if (!h) return;
    var get = function (k) {
      if (typeof h.get === 'function') return h.get(k);
      if (Array.isArray(h)) { for (var i = 0; i < h.length; i++) if (String(h[i][0]).toLowerCase() === k.toLowerCase()) return h[i][1]; return null; }
      for (var key in h) if (key.toLowerCase() === k.toLowerCase()) return h[key];
      return null;
    };
    ['X-Session-Id', 'X-Conversation-Id'].forEach(function (k) { var v = get(k); if (v) state.headers[k] = v; });
    reportSession();
  }
  var reportedSession = null;
  function reportSession() {
    var id = sessionId();
    if (id && id !== reportedSession) { reportedSession = id; send({ kind: 'session', id: id }); }
  }
  function log(step, ok, detail) { send({ kind: 'log', step: step, ok: !!ok, detail: detail || '' }); }

  function learn(url, data) {
    var path = url.replace(/^https:\/\/servicing-api-card\.apple\.com\/ccs\/v1\/web\//, '').split('?')[0];
    if (path === 'users/accounts/' || path === 'users/accounts') {
      var a = data && data.accounts && data.accounts[0];
      if (a && a.account && a.account.accountId) {
        if (!state.accountId) { state.accountId = a.account.accountId; reportSession(); send({ kind: 'signed-in' }); }
        state.accountId = a.account.accountId;
      }
    } else if (/^users\/accounts\/[^/]+$/.test(path) && data && data.accountDetails) {
      state.accountId = data.accountId || state.accountId;
      state.timeZone = data.productTimeZone || state.timeZone;
      state.createdDate = data.accountDetails.createdDate || state.createdDate;
      (data.supportedFeatures || []).forEach(function (f) {
        if (f && f.identifier === 'exportTransactionDataRange' && f.minimumDate) state.minimumDate = f.minimumDate;
      });
    } else if (/^savings\/users\/accounts\/?$/.test(path) && data && data.accounts) {
      state.savingsIds = data.accounts.map(function (x) { return (x.account || x).accountId; }).filter(Boolean);
    }
    reportSession();
    maybeStartSync();
  }

  // ---- fetch / XHR hooks ------------------------------------------------------------------
  var payApi = null; // result of the payment request after you approved it
  var paySent = false;
  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function (input, init) {
      var url = typeof input === 'string' ? input : (input && input.url) || '';
      if (isApi(url)) rememberHeaders((init && init.headers) || (input && input.headers));
      var method = String((init && init.method) || (input && input.method) || 'GET').toUpperCase();
      return origFetch.apply(this, arguments).then(function (res) {
        if (isApi(url) && paySent && method === 'POST' && /payments?\b/i.test(url)) payApi = { ok: res.ok, status: res.status };
        if (isApi(url)) {
          try {
            var ct = res.headers.get('content-type') || '';
            res.clone().text().then(function (t) { maybeJson(res.url || url, ct, t); }).catch(function () {});
          } catch (e) {}
        }
        return res;
      });
    };
  }
  var origOpen = XMLHttpRequest.prototype.open;
  var origSend = XMLHttpRequest.prototype.send;
  var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.open = function (method, url) { this.__acUrl = url; this.__acMethod = method; return origOpen.apply(this, arguments); };
  XMLHttpRequest.prototype.setRequestHeader = function (k, v) {
    if (isApi(this.__acUrl)) { var o = {}; o[k] = v; rememberHeaders(o); }
    return origSetHeader.apply(this, arguments);
  };
  XMLHttpRequest.prototype.send = function () {
    var xhr = this;
    if (isApi(xhr.__acUrl)) {
      xhr.addEventListener('load', function () {
        if (paySent && /^POST$/i.test(xhr.__acMethod || '') && /payments?\b/i.test(xhr.__acUrl)) payApi = { ok: xhr.status >= 200 && xhr.status < 300, status: xhr.status };
        try {
          if (xhr.responseType === '' || xhr.responseType === 'text') maybeJson(xhr.responseURL || xhr.__acUrl, xhr.getResponseHeader('content-type'), xhr.responseText);
          else if (xhr.responseType === 'json' && xhr.response) maybeJson(xhr.responseURL || xhr.__acUrl, 'json', JSON.stringify(xhr.response));
        } catch (e) {}
      });
    }
    return origSend.apply(this, arguments);
  };

  // ---- app-driven sync ---------------------------------------------------------------------
  function uuid() {
    if (window.crypto && crypto.randomUUID) return crypto.randomUUID();
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
      var r = Math.random() * 16 | 0; return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16);
    });
  }
  function sessionId() {
    try { return state.headers['X-Session-Id'] || sessionStorage.getItem('sessionId'); } catch (e) { return state.headers['X-Session-Id']; }
  }
  function api(path, opts) {
    opts = opts || {};
    var headers = { 'X-Request-Id': uuid() };
    if (sessionId()) headers['X-Session-Id'] = sessionId();
    if (state.headers['X-Conversation-Id']) headers['X-Conversation-Id'] = state.headers['X-Conversation-Id'];
    // No Content-Type: Apple's API only allows Authorization, X-Session-Id, X-SessionToken-Id, X-Request-Id,
    // X-Conversation-Id and X-Client-Encryption-Key in cross-site requests (CORS). Adding Content-Type makes the
    // browser block the request ("Failed to fetch"). card.apple.com itself sends the JSON body as plain text.
    return origFetch.call(window, API + path, { method: opts.method || 'GET', headers: headers, credentials: 'include', body: opts.body })
      .then(function (res) {
        if (!res.ok) {
          return res.text().then(function (t) {
            var code = ''; try { var j = JSON.parse(t); code = j.statusCode || j.errorCode || ''; } catch (e) {}
            throw new Error('HTTP ' + res.status + (code ? ' (' + code + ')' : ''));
          });
        }
        return res.text();
      })
      .then(function (t) {
        send({ kind: 'json', url: API + path, body: t });
        var data = t ? JSON.parse(t) : {};
        learn(API + path, data); // our own responses also tell us the open date, export range, etc.
        return data;
      });
  }

  // "2026-01-01T00:00:00-0500" in the account's time zone, the format the export endpoint expects.
  function stamp(d, endOfDay) {
    var tz = state.timeZone || 'America/New_York';
    var parts = {};
    new Intl.DateTimeFormat('en-US', { timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', hourCycle: 'h23' })
      .formatToParts(d).forEach(function (p) { parts[p.type] = p.value; });
    var hourTz = parseInt(parts.hour, 10) % 24;
    var off = hourTz - d.getUTCHours(); if (off > 12) off -= 24; if (off < -12) off += 24;
    var sign = off >= 0 ? '+' : '-';
    var hh = String(Math.abs(off)).padStart(2, '0');
    return parts.year + '-' + parts.month + '-' + parts.day + 'T' + (endOfDay ? '23:59:59' : '00:00:00') + sign + hh + '00';
  }
  function b64ToText(b64) {
    var bin = atob(b64);
    var bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder('utf-8').decode(bytes);
  }

  // "2024-03-10" → that calendar day at noon local time (new Date("2024-03-10") would be UTC midnight,
  // i.e. the previous day in US time zones).
  function day(s) {
    if (!s) return null;
    var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(s));
    var d = m ? new Date(+m[1], +m[2] - 1, +m[3], 12) : new Date(s);
    return isNaN(d.getTime()) ? null : d;
  }

  function exportAll(id) {
    var today = new Date();
    // Earliest day Apple allows, but never before the account was opened. Apple Card launched Aug 2019.
    var start = day(state.minimumDate) || day(state.createdDate) || new Date(2019, 7, 1, 12);
    var opened = day(state.createdDate);
    if (opened && opened > start) start = opened;
    // Quick refreshes only re-read the last ~2.5 months; the app keeps everything older.
    var light = !!window.__acLight;
    if (light) {
      var recent = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 75, 12);
      if (recent > start) start = recent;
    }
    var ranges = [];
    var cur = new Date(start.getFullYear(), start.getMonth(), start.getDate(), 12);
    while (cur <= today) {
      var end = new Date(cur.getFullYear() + 1, cur.getMonth(), cur.getDate() - 1, 12);   // ≤ 1 year per request
      if (end > today) end = today;
      ranges.push([new Date(cur), new Date(end)]);
      cur = new Date(end.getFullYear(), end.getMonth(), end.getDate() + 1, 12);
    }
    var header = null, rows = [], failed = 0;
    // newest first, so a partial failure still yields recent activity
    function label(r) { return r[0].toISOString().slice(0, 10) + '…' + r[1].toISOString().slice(0, 10); }
    function fetchRange(r) {
      return api('users/accounts/' + id + '/exportTransactionData', {
        method: 'POST',
        body: JSON.stringify({ fileFormat: 'csv', beginDate: stamp(r[0], false), endDate: stamp(r[1], true) }),
      }).then(function (res) {
        if (!res || !res.transactionData) throw new Error('no transactionData in response (keys: ' + Object.keys(res || {}).join(',') + ')');
        return b64ToText(res.transactionData).replace(/\r/g, '').split('\n').filter(function (l) { return l.trim().length; });
      });
    }
    function take(lines, r) {
      if (!lines.length) return;
      if (!header) header = lines[0];
      rows = rows.concat(lines.slice(1));
      log('Transactions ' + label(r), true, (lines.length - 1) + ' rows; columns: ' + lines[0]);
    }
    // If Apple rejects a whole year, try it again in 3-month pieces.
    function quarters(r) {
      var out = [], cur = new Date(r[0]);
      while (cur <= r[1]) {
        var end = new Date(cur.getFullYear(), cur.getMonth() + 3, cur.getDate() - 1, 12);
        if (end > r[1]) end = new Date(r[1]);
        out.push([new Date(cur), end]);
        cur = new Date(end.getFullYear(), end.getMonth(), end.getDate() + 1, 12);
      }
      return out;
    }
    return ranges.reverse().reduce(function (p, r, i) {
      return p.then(function () {
        send({ kind: 'sync-progress', step: 'Reading transactions from ' + r[0].getFullYear(), pct: 0.55 + 0.4 * i / ranges.length });
        return fetchRange(r).then(function (lines) { take(lines, r); }).catch(function (e) {
          log('Transactions ' + label(r), false, (e && e.message) + '; retrying in 3-month pieces');
          return quarters(r).reduce(function (q, part) {
            return q.then(function () {
              return fetchRange(part).then(function (lines) { take(lines, part); })
                .catch(function (e2) { failed++; log('Transactions ' + label(part), false, e2 && e2.message); });
            });
          }, Promise.resolve());
        });
      });
    }, Promise.resolve()).then(function () {
      if (header) send({ kind: 'csv-sync', complete: failed === 0 && !light, body: [header].concat(rows).join('\n') });
      else log('Transactions', false, 'export returned nothing for ' + ranges.length + ' year range(s), starting ' + start.toDateString());
      return { years: ranges.length, failed: failed };
    });
  }

  // Open a page that only exists inside the site (Installments, Statements…) once you're signed in.
  var routed = false;
  function goToRoute() {
    var route = window.__acRoute;
    if (routed || !route || !state.accountId) return;
    routed = true;
    setTimeout(function () {
      if (location.pathname === route) return;
      try {
        history.pushState({}, '', route);
        window.dispatchEvent(new PopStateEvent('popstate', { state: {} }));
        send({ kind: 'routed', route: route });
      } catch (e) {}
    }, 1200);
  }

  // ---- payment pre-fill ------------------------------------------------------------------
  // When the app opens this page to pay an amount: fill it into card.apple.com's payment form and
  // press the form's "Pay Now", which only opens Apple's "Confirm and Authorize Payment" screen.
  // The payment is sent only when YOU tap Pay Now on that confirmation screen; this never does.
  var payStarted = false;
  function findButton(re) {
    var els = document.querySelectorAll('ui-button, button, [role=button]');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.closest('.ac-modal-pane, [role=dialog]')) continue;
      if (re.test(el.textContent || '') && el.getAttribute('aria-disabled') !== 'true') return el.tagName === 'BUTTON' && el.parentElement && el.parentElement.tagName === 'UI-BUTTON' ? el.parentElement : el;
    }
    return null;
  }

  function prefillPayment() {
    var amount = window.__acPayAmount;
    if (payStarted || !amount || !state.accountId) return;
    payStarted = true;
    var tries = 0, openedMore = false;
    var timer = setInterval(function () {
      if (++tries > 80) { clearInterval(timer); log('Payment', false, 'payment form not found; page says: ' + txt(document.querySelector('main')).slice(0, 160)); send({ kind: 'pay-fill-failed', reason: 'payment form not found' }); return; } // ~20s
      var form = document.querySelector('form.one-time-payment');
      var input = form && form.querySelector('input.currency-input-primary');
      if (!input) {
        // Nothing due right now (paid, scheduled or processing): the form sits behind "Pay More" / "Pay Early".
        if (!openedMore) {
          var more = findButton(/^\s*(Pay More|Pay Early)\s*$/i);
          if (more) { openedMore = true; log('Payment', true, 'pressed ' + txt(more)); more.click(); tries = Math.min(tries, 40); return; }
        }
        if (tries > 24 && !openedMore && document.querySelector('main') && /No Balance|You have no balance/i.test(document.querySelector('main').innerText || '')) {
          clearInterval(timer); send({ kind: 'pay-fill-failed', reason: 'there\u2019s no balance to pay' }); return;
        }
        return;
      }
      clearInterval(timer);
      log('Payment', true, 'amount box found');
      try {
        input.focus();
        var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
        setter.call(input, amount);
        input.dispatchEvent(new Event('input', { bubbles: true }));
        input.dispatchEvent(new Event('change', { bubbles: true }));
        input.blur();
      } catch (e) { send({ kind: 'pay-fill-failed', reason: 'could not type the amount' }); return; }
      // Give the page a moment to validate the amount, then open the confirmation screen.
      setTimeout(function () {
        var btn = form.querySelector('.pay-one-time') || form.querySelector('ui-button[aria-haspopup=dialog], button[aria-haspopup=dialog]');
        var inner = btn && (btn.querySelector('button') || btn);
        var disabled = !btn || btn.hasAttribute('disabled') || btn.getAttribute('aria-disabled') === 'true' || (inner && inner.disabled);
        if (disabled) { send({ kind: 'pay-fill-failed', reason: 'Apple didn\u2019t accept $' + amount }); return; }
        log('Payment', true, 'amount accepted; opening Apple\u2019s confirmation');
        btn.click();
        var waits = 0;
        var w = setInterval(function () {
          if (document.querySelector('.confirm-and-authorize-layout')) {
            clearInterval(w);
            log('Payment', true, 'confirmation screen open');
            // Let the dialog finish rendering (bank name loads with it), then hand its details to the app.
            setTimeout(function () { send(Object.assign({ kind: 'pay-ready', amount: amount }, readConfirmation())); }, 400);
          }
          else if (++waits > 40) { clearInterval(w); log('Payment', false, 'confirmation screen didn\u2019t open'); send({ kind: 'pay-fill-failed', reason: 'confirmation screen didn\u2019t open' }); }
        }, 250);
      }, 700);
    }, 250);
  }

  function txt(el) { return el ? String(el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim() : ''; }
  function money(t) { var m = String(t || '').replace(/,/g, '').match(/(\d+(?:\.\d+)?)/); return m ? parseFloat(m[1]) : NaN; }

  // What Apple's "Confirm and Authorize Payment" screen says, so the app can show it natively.
  function readConfirmation() {
    var root = document.querySelector('.confirm-and-authorize-layout');
    if (!root) return {};
    var rows = [], bank = '', banks = 1;
    var rowEls = root.querySelectorAll('.confirm-payment-content .flexible-row');
    for (var i = 0; i < rowEls.length; i++) {
      var kids = rowEls[i].children;
      if (kids.length < 2) continue;
      var label = txt(kids[0]), value = txt(kids[1]);
      if (i === 0) {
        bank = value;
        if (kids[1].querySelector('[aria-haspopup=menu]')) banks = 2; // more than one bank to choose from
      } else if (label) rows.push({ label: label, value: value });
    }
    var actions = root.parentElement ? root.parentElement.querySelectorAll('.confirm-payment-actions ui-button, .confirm-payment-actions button') : [];
    var payLabel = '';
    for (var j = 0; j < actions.length; j++) { var t = txt(actions[j]); if (/^Pay\b/i.test(t)) { payLabel = t; break; } }
    return {
      title: txt(root.querySelector('.confirm-payment-title')) || 'Confirm and Authorize Payment',
      bank: bank, banks: banks, rows: rows,
      summaryLabel: txt(root.querySelector('.confirm-payment-summary-label')),
      summaryAmount: txt(root.querySelector('.confirm-payment-summary-amount')),
      note: txt(root.querySelector('.confirm-payment-content footer, .confirm-payment-content .footer')),
      hint: txt(root.querySelector('.confirm-payment-hint')),
      payLabel: payLabel || 'Pay Now',
    };
  }

  // Called by the app only after you tap Pay Now in the app (and authenticate). Presses Apple's own
  // Pay Now on the confirmation screen, after checking the amount there is the one you chose.
  window.__acConfirmPay = function (expected) {
    if (paySent) return 'already';
    var root = document.querySelector('.confirm-and-authorize-layout');
    if (!root) { send({ kind: 'pay-error', reason: 'Apple\u2019s confirmation screen closed. Please try again.' }); return 'no-dialog'; }
    var shown = money(txt(root.querySelector('.confirm-payment-summary-amount')));
    if (!(Math.abs(shown - parseFloat(expected)) < 0.005)) {
      send({ kind: 'pay-error', reason: 'Apple shows a different amount (' + txt(root.querySelector('.confirm-payment-summary-amount')) + '). Nothing was paid.' });
      return 'mismatch';
    }
    var scope = root.parentElement || root;
    var btns = scope.querySelectorAll('.confirm-payment-actions ui-button');
    var pay = null;
    for (var i = 0; i < btns.length; i++) if (/^Pay\b/i.test(txt(btns[i]))) { pay = btns[i]; break; }
    if (!pay || pay.getAttribute('aria-disabled') === 'true') { send({ kind: 'pay-error', reason: 'Apple\u2019s Pay Now button isn\u2019t available. Nothing was paid.' }); return 'no-button'; }
    paySent = true;
    log('Payment', true, 'you approved; pressing Apple\u2019s ' + txt(pay));
    var live = document.getElementById('cw-aria-live-region');
    var liveBefore = live ? txt(live) : '';
    pay.click();
    var ticks = 0;
    var watch = setInterval(function () {
      ticks++;
      var l = document.getElementById('cw-aria-live-region');
      var now = l ? txt(l) : '';
      if (now !== liveBefore && /payment (scheduled|sent|submitted)/i.test(now)) { clearInterval(watch); send({ kind: 'pay-done', message: 'Payment scheduled' }); return; }
      if (payApi && payApi.ok && !document.querySelector('.confirm-and-authorize-layout')) { clearInterval(watch); send({ kind: 'pay-done', message: 'Payment scheduled' }); return; }
      var err = document.querySelector('.error-alert-pane, [role=alertdialog]');
      if (err && txt(err)) { clearInterval(watch); send({ kind: 'pay-error', reason: txt(err).replace(/\s*(OK|Try Again)$/i, '') }); return; }
      if (payApi && !payApi.ok && ticks > 8) { clearInterval(watch); send({ kind: 'pay-error', reason: 'Apple couldn\u2019t schedule the payment (error ' + payApi.status + ').' }); return; }
      if (ticks > 240) { clearInterval(watch); log('Payment', false, 'no answer from Apple after 60s; page says: ' + txt(document.querySelector('.ac-modal-pane, main')).slice(0, 200)); send({ kind: 'pay-unknown' }); } // ~60s
    }, 250);
    return 'sent';
  };

  // ---- live refresh ------------------------------------------------------------------------
  // The app keeps this page open (out of sight) while you use it and calls this every ~30 seconds.
  // It re-reads your account in place (no page reload) and, when anything changed — or every few
  // minutes anyway — your recent transactions.
  var lastSig = null, refreshing = false, refreshCount = 0;
  window.__acRefresh = function () {
    if (refreshing || state.syncing || !state.accountId || window.__acPayAmount) return 'busy';
    refreshing = true;
    refreshCount++;
    var id = state.accountId;
    var changed = false;
    api('users/accounts/' + id).then(function (acct) {
      var d = (acct && acct.accountDetails) || {};
      var sig = JSON.stringify([d.currentBalance, d.adjustedBalance, d.pendingPurchases, d.availableCredit, d.remainingBalanceDue, d.paymentsAndCredits, d.purchases, d.installmentBalance]);
      changed = lastSig !== null && sig !== lastSig;
      lastSig = sig;
      return api('users/accounts/' + id + '/payments').catch(function () {})
        .then(function () { if (refreshCount % 10 === 1) return api('users/accounts/' + id + '/fundingSources').catch(function () {}); });
    }).then(function () {
      if (changed || refreshCount % 6 === 0) {
        window.__acLight = true;
        return exportAll(id).catch(function () {});
      }
    }).then(function () {
      refreshing = false;
      send({ kind: 'refresh-done', changed: changed });
    }, function (e) {
      refreshing = false;
      var m = String(e && e.message || e);
      if (/HTTP (401|403)/.test(m)) send({ kind: 'session-ended', detail: m });
      else send({ kind: 'refresh-failed', detail: m });
    });
    return 'started';
  };

  function maybeStartSync() {
    goToRoute();
    prefillPayment();
    if (window.__acPayAmount) return; // a payment visit: no full sync, just the payment
    if (state.syncing || state.synced || !state.accountId) return;
    state.syncing = true;
    var id = state.accountId;
    var errors = [];
    var step = function (name, p) {
      return p.then(function (r) { log(name, true); return r; })
        .catch(function (e) { var m = String(e && e.message || e); errors.push(name + ': ' + m); log(name, false, m); });
    };
    send({ kind: 'sync-start' });
    // Give the page a moment to finish its own start-up requests (they also feed the app).
    setTimeout(function () {
      log('Session', !!sessionId(), sessionId() ? 'session header found' : 'no session header; using cookies');
      var prog = function (pct, name) { send({ kind: 'sync-progress', step: name, pct: pct }); };
      prog(0.15, 'Reading your balance');
      step('Account', api('users/accounts/' + id))
        .then(function () { prog(0.25, 'Reading statements'); return step('Statements', api('users/accounts/' + id + '/statements')); })
        .then(function () { prog(0.35, 'Reading payments'); return step('Scheduled payments', api('users/accounts/' + id + '/payments')); })
        .then(function () { return step('Bank accounts', api('users/accounts/' + id + '/fundingSources')); })
        .then(function () {
          prog(0.45, 'Reading Savings');
          return step('Savings', api('savings/users/accounts/').then(function (list) {
            var ids = ((list && list.accounts) || []).map(function (x) { return (x.account || x).accountId; }).filter(Boolean);
            return ids.reduce(function (p, sid) {
              return p.then(function () { return step('Savings account', api('savings/users/accounts/' + sid)); })
                .then(function () { return step('Savings statements', api('savings/users/accounts/' + sid + '/documents')); });
            }, Promise.resolve());
          }));
        })
        .then(function () { prog(0.55, 'Reading transactions'); return exportAll(id).catch(function (e) { errors.push('export: ' + e.message); log('Transactions', false, e.message); return { failed: 1 }; }); })
        .then(function (r) {
          state.syncing = false; state.synced = true;
          send({ kind: 'sync-done', errors: errors, exportFailures: (r && r.failed) || 0 });
        });
    }, 1500);
  }

  // ---- "Export Transactions" clicks made by hand still work ----------------------------------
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
    if (href.indexOf('blob:') === 0 && blobs[href] && /\.csv$/i.test(name)) {
      blobs[href].text().then(function (t) { send({ kind: 'csv', name: name, body: t }); });
      return true;
    }
    return false;
  }
  var origClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.hasAttribute('download')) handleDownload(this); // still let the page's own download happen
    return origClick.apply(this, arguments);
  };

  // ---- open Apple's sign-in form straight away ----------------------------------------------
  // The landing page's main panel doesn't paint in Android WebView, leaving only a small
  // "Sign In" button in the corner. Press it for the user, once per page load.
  var tries = 0;
  var opener = setInterval(function () {
    if (++tries > 60 || state.accountId) return clearInterval(opener); // ~18s, or already signed in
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

  // ---- notice a page that's stuck before sign-in ---------------------------------------------
  // When a sign-in goes wrong, card.apple.com can end up showing nothing at all: no sign-in form,
  // no content, just the WebView's black background. Tell the app after 8 s of that, so it can
  // offer to reconnect; and again if the page comes back by itself.
  // Likewise if Apple's sign-in window was open and then went away without signing you in
  // (cancelled, failed or timed-out sign-in); the page left behind is often blank in WebView.
  var blankFor = 0, stuckSent = false, sawSignIn = false, signInGoneFor = 0;
  function signInFrame() { return !!document.querySelector('iframe[src*="idmsa.apple.com"]'); }
  function showsSomething() {
    if (sawSignIn && signInGoneFor >= 6) return false;
    if (document.querySelector('iframe[src*="idmsa.apple.com"]')) return true;
    var b = document.body;
    if (!b) return false;
    return (b.innerText || '').replace(/\s+/g, ' ').trim().length > 30;
  }
  var watcher = setInterval(function () {
    if (state.accountId) { // signed in: the rest of this script takes over
      clearInterval(watcher);
      if (stuckSent) send({ kind: 'unstuck' });
      return;
    }
    if (signInFrame()) { sawSignIn = true; signInGoneFor = 0; } else if (sawSignIn) signInGoneFor++;
    if (sawSignIn && signInGoneFor === 6 && !stuckSent) {
      stuckSent = true;
      send({ kind: 'stuck', detail: 'sign-in window closed without signing in' });
      return;
    }
    if (showsSomething()) {
      blankFor = 0;
      if (stuckSent) { stuckSent = false; send({ kind: 'unstuck' }); }
      return;
    }
    if (++blankFor >= 8 && !stuckSent) {
      stuckSent = true;
      send({ kind: 'stuck', detail: location.pathname + (document.body ? '' : ', no page body') });
    }
  }, 1000);

  send({ kind: 'ready', url: location.href });
})();
