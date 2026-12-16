/*
 * Injected into the Paytm dashboard pages inside the app's WebView.
 *
 * Goal: show the transaction NOTE (comment, e.g. GSC2151220260407) and the AMOUNT
 * directly on every row of the Transactions list, so you don't have to open each
 * payment to see them.
 *
 * Where the note comes from (it is learned, then remembered on this phone):
 *   1. Paytm's own network responses: any JSON the page loads that contains a
 *      "GSC..." value is matched to its transaction id.
 *   2. The payment detail screen: when "Comment: GSC..." is on screen it is
 *      saved against that payment's Transaction ID / Order ID.
 * Rows are matched by the last 5+ characters of the Txn ID (the list masks the rest).
 * Nothing leaves the WebView; the cache lives in the Paytm page's localStorage.
 */
(function () {
  if (window.__gscNotesInstalled) return;
  window.__gscNotesInstalled = true;

  var STORE = '__gsc_notes_v1';
  var NOTE_RE = /GSC[A-Za-z0-9._\/\-]*/i;
  var cache = {};
  try { cache = JSON.parse(localStorage.getItem(STORE) || '{}') || {}; } catch (e) { cache = {}; }

  function save() {
    try {
      var keys = Object.keys(cache);
      if (keys.length > 800) keys.slice(0, keys.length - 800).forEach(function (k) { delete cache[k]; });
      localStorage.setItem(STORE, JSON.stringify(cache));
    } catch (e) { }
  }

  function cleanNote(s) { return String(s).replace(/[._\/\-]+$/, ''); }
  function norm(s) { return String(s).replace(/[^A-Za-z0-9]/g, ''); }
  function keyOf(id) { var n = norm(id); return n.length >= 5 ? n.slice(-5).toLowerCase() : null; }

  function remember(ids, note, amount) {
    var changed = false;
    ids.forEach(function (id) {
      var k = keyOf(id);
      if (!k) return;
      var old = cache[k] || {};
      if (old.note !== note || (amount && old.amount !== amount)) {
        cache[k] = { note: note, amount: amount || old.amount || '' };
        changed = true;
      }
    });
    if (changed) save();
    return changed;
  }

  // ── 1. learn from Paytm's own JSON responses ──────────────────────
  function idsOf(o) {
    var out = [];
    Object.keys(o).forEach(function (k) {
      var v = o[k];
      if ((typeof v === 'string' || typeof v === 'number') && /txn|trans|order|rrn|utr|ref|^id$/i.test(k)) {
        var s = norm(v);
        if (s.length >= 6) out.push(s);
      }
    });
    return out;
  }
  function amountOf(o) {
    var a = '';
    Object.keys(o).forEach(function (k) {
      var v = o[k];
      if (!a && (typeof v === 'string' || typeof v === 'number') && /amount|amt/i.test(k) && /^[0-9.,]+$/.test(String(v)))
        a = '\u20B9' + v;
    });
    return a;
  }
  function attribute(chain, note) {
    for (var j = chain.length - 1; j >= 0 && j >= chain.length - 5; j--) {
      var o = chain[j];
      if (!o || Array.isArray(o)) continue;
      var ids = idsOf(o);
      if (ids.length) return remember(ids, note, amountOf(o));
    }
    return false;
  }
  function scanJson(root) {
    var visits = 0, changed = false;
    (function visit(node, chain, depth) {
      if (++visits > 30000 || depth > 14) return;
      if (typeof node === 'string') {
        var m = node.match(NOTE_RE);
        if (m && attribute(chain, cleanNote(m[0]))) changed = true;
        return;
      }
      if (node === null || typeof node !== 'object') return;
      var next = chain.concat([node]);
      Object.keys(node).forEach(function (k) { visit(node[k], next, depth + 1); });
    })(root, [], 0);
    if (changed) schedule();
  }
  function handleText(t) {
    if (!t || t.length > 5000000 || !/gsc/i.test(t)) return;
    try { scanJson(JSON.parse(t)); } catch (e) { }
  }

  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function () {
      var p = origFetch.apply(this, arguments);
      try {
        p.then(function (r) {
          try { r.clone().text().then(handleText).catch(function () { }); } catch (e) { }
        }).catch(function () { });
      } catch (e) { }
      return p;
    };
  }
  var origSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function () {
    this.addEventListener('load', function () {
      try {
        if (this.responseType === '' || this.responseType === 'text') handleText(this.responseText);
        else if (this.responseType === 'json' && this.response) scanJson(this.response);
      } catch (e) { }
    });
    return origSend.apply(this, arguments);
  };

  // ── 2. learn from the payment detail screen ───────────────────────
  function pageLines() {
    var t = document.body ? (document.body.innerText || '') : '';
    return t.split('\n').map(function (s) { return s.trim(); }).filter(Boolean);
  }
  function valueAfter(ls, labelRe) {
    for (var i = 0; i < ls.length; i++) {
      if (labelRe.test(ls[i])) {
        var rest = ls[i].replace(labelRe, '').replace(/\s*Copy\s*$/i, '').trim();
        if (rest) return rest;
        if (ls[i + 1] && !/^Copy$/i.test(ls[i + 1])) return ls[i + 1].replace(/\s*Copy\s*$/i, '').trim();
      }
    }
    return '';
  }
  function scrapeDetail() {
    var ls = pageLines();
    var c = valueAfter(ls, /^Comment\s*:?/i);
    var m = c && c.match(NOTE_RE);
    if (!m) return false;
    var ids = [];
    [/^Transaction ID\s*:?/i, /^Order ID\s*:?/i, /^Txn ID\s*:?/i].forEach(function (re) {
      var v = valueAfter(ls, re);
      if (v) ids.push(v);
    });
    var amt = valueAfter(ls, /^Payment Amount\s*:?/i) || valueAfter(ls, /^Settled Amount\s*:?/i);
    return remember(ids, cleanNote(m[0]), amt ? amt.replace(/\s+/g, '') : '');
  }

  // ── 3. show it on every row of the list ───────────────────────────
  var ROW_RE = /^Txn ID\s*:?\s*[*\u2022\s]*([A-Za-z0-9]+)\s*(?:Copy)?$/i;

  function rowAmount(anchor) {
    var row = anchor;
    for (var i = 0; i < 6 && row.parentElement; i++) {
      var p = row.parentElement;
      var txt = p.innerText || '';
      if ((txt.match(/Txn ID/gi) || []).length > 1) break;   // that is the whole list, stop
      row = p;
      if (/\u20B9/.test(txt)) break;
    }
    var m = (row.innerText || '').match(/\u20B9\s?[0-9][0-9,]*(?:\.[0-9]+)?/);
    return m ? m[0].replace(/\s+/g, '') : '';
  }

  function setBadge(anchor, id) {
    var host = anchor.closest('div') || anchor;
    var info = cache[keyOf(id)] || {};
    var amount = rowAmount(anchor) || info.amount || '';
    var badge = host.nextElementSibling;
    if (!badge || !badge.classList || !badge.classList.contains('gsc-badge')) {
      badge = document.createElement('div');
      badge.className = 'gsc-badge';
      badge.style.cssText = 'margin:8px 0;padding:8px 12px;border-left:4px solid #00a884;'
        + 'background:rgba(0,168,132,.16);border-radius:6px;font-size:15px;line-height:1.4;'
        + 'color:#e9edef;font-weight:700;word-break:break-all;';
      host.insertAdjacentElement('afterend', badge);
    }
    var text = info.note
      ? 'Note: ' + info.note + (amount ? '   \u2022   ' + amount : '')
      : 'Note: \u2014 (open once to load)' + (amount ? '   \u2022   ' + amount : '');
    if (badge.textContent !== text) badge.textContent = text;
    badge.style.opacity = info.note ? '1' : '0.65';
  }

  function annotateList() {
    if (!document.body) return;
    var matched = [];
    var els = document.body.querySelectorAll('div,span,p,li');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      var t = (el.innerText || '').trim();
      if (t.length < 8 || t.length > 60) continue;
      var m = t.match(ROW_RE);
      if (m) matched.push({ el: el, id: m[1] });
    }
    matched.forEach(function (a) {
      var inner = matched.some(function (b) { return b !== a && a.el.contains(b.el); });
      if (!inner) setBadge(a.el, a.id);   // deepest element only
    });
  }

  // ── run ───────────────────────────────────────────────────────────
  var timer = null;
  function tick() {
    timer = null;
    try { scrapeDetail(); annotateList(); } catch (e) { }
  }
  function schedule() { if (!timer) timer = setTimeout(tick, 300); }

  try {
    new MutationObserver(schedule).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) { }
  setInterval(tick, 2000);
  schedule();
})();
