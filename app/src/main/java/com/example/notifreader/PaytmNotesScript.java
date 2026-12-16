package com.example.notifreader;

/**
 * JavaScript injected into Paytm dashboard pages inside the Website tab's WebView.
 * For every row of the Transactions list it shows THAT payment's own comment (whatever it
 * says, or "none") and amount. Each payment not read yet is opened ONCE, its comment is read,
 * the payment is uploaded through the app (GscBridge.upload) and the page goes back.
 * Built into the app, so there is no separate file to place anywhere.
 * "__GSC_TOKEN__" is replaced by MainActivity with a random per-run value.
 */
final class PaytmNotesScript {
    private PaytmNotesScript() { }

    static final String JS =
            "(function () {\n" +
            "  if (window.__gscNotesInstalled) return;\n" +
            "  window.__gscNotesInstalled = true;\n" +
            "\n" +
            "  var TOKEN = '__GSC_TOKEN__';          // filled in by the app; page scripts do not know it\n" +
            "  var BR = window.GscBridge;            // kept in a local so a page script cannot swap it later\n" +
            "  var STORE = '__gsc_notes_v3';         // v3: keyed by the full visible Txn ID (old caches are ignored)\n" +
            "  var RUPEE = '₹';\n" +
            "  var ZW = '​';   // invisible prefix: our bar's text must never match Paytm's own \"Comment:\" label\n" +
            "  var GSC_RE = /(?:^|[^A-Za-z0-9])(GSC[A-Za-z0-9._\\/\\-]*)/i;\n" +
            "  var cache = {};\n" +
            "  try { cache = JSON.parse(localStorage.getItem(STORE) || '{}') || {}; } catch (e) { cache = {}; }\n" +
            "\n" +
            "  function save() {\n" +
            "    try {\n" +
            "      var keys = Object.keys(cache);\n" +
            "      if (keys.length > 1500) keys.slice(0, keys.length - 1500).forEach(function (k) { delete cache[k]; });\n" +
            "      localStorage.setItem(STORE, JSON.stringify(cache));\n" +
            "    } catch (e) { }\n" +
            "  }\n" +
            "  function cleanNote(s) { return String(s).replace(/[._\\/\\-]+$/, ''); }\n" +
            "  function norm(s) { return String(s).replace(/[^A-Za-z0-9]/g, ''); }\n" +
            "  // One payment = one key = the whole visible part of its Txn ID (e.g. \"923313\" from \"*****923313\").\n" +
            "  // (The old key was the last 5 characters of \"...923313Copy\" = \"3copy\", so many rows shared one key.)\n" +
            "  function keyOf(id) { var n = norm(id).replace(/copy$/i, '').toLowerCase(); return n.length >= 4 ? n : null; }\n" +
            "\n" +
            "  // ── reading the payment details screen ────────────────────────────\n" +
            "  function bodyText() { return document.body ? (document.body.innerText || document.body.textContent || '') : ''; }\n" +
            "  function pageLines() {\n" +
            "    return bodyText().split('\\n').map(function (s) { return s.trim(); }).filter(Boolean);\n" +
            "  }\n" +
            "  function valueAfter(ls, labelRe) {\n" +
            "    for (var i = 0; i < ls.length; i++) {\n" +
            "      if (labelRe.test(ls[i])) {\n" +
            "        var rest = ls[i].replace(labelRe, '').replace(/\\s*Copy\\s*$/i, '').trim();\n" +
            "        if (rest) return rest;\n" +
            "        if (ls[i + 1] && !/^Copy$/i.test(ls[i + 1])) return ls[i + 1].replace(/\\s*Copy\\s*$/i, '').trim();\n" +
            "      }\n" +
            "    }\n" +
            "    return '';\n" +
            "  }\n" +
            "  // The text of the \"Comment:\" row, whatever it says. null = there is no Comment row at all.\n" +
            "  function commentValue(ls) {\n" +
            "    for (var i = 0; i < ls.length; i++) {\n" +
            "      var m = ls[i].match(/^Comment\\b\\s*:?\\s*(.*)$/i);\n" +
            "      if (!m) continue;\n" +
            "      var rest = m[1].replace(/\\s*Copy\\s*$/i, '').trim();\n" +
            "      if (rest) return rest;\n" +
            "      var next = (ls[i + 1] || '').replace(/\\s*Copy\\s*$/i, '').trim();\n" +
            "      if (next && !/:\\s*$/.test(next) && !/^(Copy|Response Code|Other Details)$/i.test(next)) return next;\n" +
            "      return '';\n" +
            "    }\n" +
            "    return null;\n" +
            "  }\n" +
            "  function looksLikeDetail() {\n" +
            "    return /Payment Option|Settlement Details|Other Details|Payment Details|Amount Details/i.test(bodyText());\n" +
            "  }\n" +
            "  function isDetailPage() { return !!document.body && looksLikeDetail(); }\n" +
            "\n" +
            "  var MONTHS = { jan: 0, feb: 1, mar: 2, apr: 3, may: 4, jun: 5, jul: 6, aug: 7, sep: 8, oct: 9, nov: 10, dec: 11 };\n" +
            "  function parseWhen(t) {   // \"15 Dec 2026, 09:32 pm\" -> milliseconds (0 if not found)\n" +
            "    var m = t.match(/(\\d{1,2})\\s+([A-Za-z]{3})[A-Za-z]*\\s+(\\d{4}),?\\s+(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm])/);\n" +
            "    if (!m) return 0;\n" +
            "    var mon = MONTHS[m[2].toLowerCase()];\n" +
            "    if (mon === undefined) return 0;\n" +
            "    var h = parseInt(m[4], 10) % 12 + (/p/i.test(m[6]) ? 12 : 0);\n" +
            "    return new Date(parseInt(m[3], 10), mon, parseInt(m[1], 10), h, parseInt(m[5], 10)).getTime();\n" +
            "  }\n" +
            "\n" +
            "  function readDetail() {\n" +
            "    var ls = pageLines(), t = ls.join('\\n');\n" +
            "    var amtLine = valueAfter(ls, /^Payment Amount\\s*:?/i) || valueAfter(ls, /^Settled Amount\\s*:?/i);\n" +
            "    var am = amtLine.match(/[0-9][0-9,]*(?:\\.[0-9]+)?/);\n" +
            "    var from = '';\n" +
            "    for (var i = 0; i < ls.length - 1; i++) if (/^FROM$/i.test(ls[i])) { from = ls[i + 1]; break; }\n" +
            "    return {\n" +
            "      comment: commentValue(ls),\n" +
            "      amount: am ? am[0].replace(/,/g, '') : '',\n" +
            "      from: from.slice(0, 60),\n" +
            "      when: parseWhen(t),\n" +
            "      received: /Payment Received/i.test(t) || (/Payment Amount/i.test(t) && !/refund/i.test(t))\n" +
            "    };\n" +
            "  }\n" +
            "  function noteOf(comment) { var m = comment && comment.match(GSC_RE); return m ? cleanNote(m[1]) : ''; }\n" +
            "\n" +
            "  // Saves what this ONE payment's screen says, and uploads the payment once (the app queues and\n" +
            "  // retries the upload; the server matches it to the QR request by the GSC note).\n" +
            "  function finish(key, d, rowAmt) {\n" +
            "    var amount = d.amount || String(rowAmt || '').replace(/[^0-9.]/g, '');\n" +
            "    var old = cache[key] || {};\n" +
            "    var sent = !!old.sent;\n" +
            "    if (!sent && d.received && amount && BR && BR.upload) {\n" +
            "      try { BR.upload(TOKEN, d.from || '', amount, noteOf(d.comment), d.when || Date.now()); sent = true; } catch (e) { }\n" +
            "    }\n" +
            "    cache[key] = { comment: d.comment || '', amount: amount ? RUPEE + amount : (old.amount || ''), checked: true, sent: sent };\n" +
            "    save();\n" +
            "  }\n" +
            "\n" +
            "  // When you open a payment yourself: learn it too (only if its own Transaction ID can be read)\n" +
            "  function scrapeDetail() {\n" +
            "    if (auto.wait || !looksLikeDetail()) return;\n" +
            "    var ls = pageLines();\n" +
            "    var v = valueAfter(ls, /^Transaction ID\\s*:?/i);\n" +
            "    var k = v ? keyOf(v) : null;\n" +
            "    if (!k || (cache[k] && cache[k].checked)) return;\n" +
            "    var d = readDetail();\n" +
            "    if (d.comment === null) return;\n" +
            "    finish(k, d, '');\n" +
            "  }\n" +
            "\n" +
            "  // ── rows of the Transactions list ─────────────────────────────────\n" +
            "  var ROW_RE = /^Txn ID\\s*:?\\s*[*•\\s]*([A-Za-z0-9]+?)\\s*(?:Copy)?$/i;\n" +
            "\n" +
            "  function findRows() {\n" +
            "    var out = [];\n" +
            "    if (!document.body) return out;\n" +
            "    var els = document.body.querySelectorAll('div,span,p,li');\n" +
            "    var matched = [];\n" +
            "    for (var i = 0; i < els.length; i++) {\n" +
            "      var t = els[i].textContent;\n" +
            "      if (!t || t.length < 8 || t.length > 60) continue;\n" +
            "      var m = t.trim().match(ROW_RE);\n" +
            "      if (m) matched.push({ el: els[i], id: m[1] });\n" +
            "    }\n" +
            "    matched.forEach(function (a) {\n" +
            "      var inner = matched.some(function (b) { return b !== a && a.el.contains(b.el); });\n" +
            "      if (!inner) out.push(a);\n" +
            "    });\n" +
            "    return out;\n" +
            "  }\n" +
            "  function rowOf(anchor) {\n" +
            "    var row = anchor;\n" +
            "    for (var i = 0; i < 10 && row.parentElement; i++) {\n" +
            "      var p = row.parentElement;\n" +
            "      var tx = p.textContent || '';\n" +
            "      if ((tx.match(/Txn ID/gi) || []).length > 1) break;   // that is the whole list\n" +
            "      if (tx.length > 400 || p === document.body) break;     // too big to be a single row\n" +
            "      row = p;\n" +
            "    }\n" +
            "    return row;\n" +
            "  }\n" +
            "  function rowAmount(row) {\n" +
            "    var m = (row.textContent || '').match(/₹\\s?[0-9][0-9,]*(?:\\.[0-9]+)?/);\n" +
            "    return m ? m[0].replace(/\\s+/g, '') : '';\n" +
            "  }\n" +
            "\n" +
            "  var auto = { tried: {}, wait: null, fails: 0, stopped: false };\n" +
            "\n" +
            "  // Full touch-like event sequence, for pages that ignore a plain .click()\n" +
            "  function fireTap(el, x, y) {\n" +
            "    ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'].forEach(function (type) {\n" +
            "      try {\n" +
            "        var Ev = type.indexOf('pointer') === 0 && window.PointerEvent ? window.PointerEvent : MouseEvent;\n" +
            "        el.dispatchEvent(new Ev(type, { bubbles: true, cancelable: true, view: window,\n" +
            "          clientX: x || 0, clientY: y || 0, button: 0, pointerType: 'touch', isPrimary: true }));\n" +
            "      } catch (e) { }\n" +
            "    });\n" +
            "  }\n" +
            "  // Real touch through the app (a trusted event; the page ignores JS-made clicks)\n" +
            "  function nativeTap(x, y) {\n" +
            "    var vv = window.visualViewport, sc = vv ? vv.scale : 1, dpr = window.devicePixelRatio || 1;\n" +
            "    BR.tap(TOKEN, (x - (vv ? vv.offsetLeft : 0)) * sc * dpr, (y - (vv ? vv.offsetTop : 0)) * sc * dpr);\n" +
            "  }\n" +
            "  // The element that holds the amount (the \"₹1\" text), found even if \"₹\" and \"1\" are separate\n" +
            "  function amountEl(row) {\n" +
            "    try {\n" +
            "      var w = document.createTreeWalker(row, NodeFilter.SHOW_TEXT, null);\n" +
            "      var n;\n" +
            "      while ((n = w.nextNode())) if (n.nodeValue.indexOf(RUPEE) >= 0 && n.parentElement) return n.parentElement;\n" +
            "    } catch (e) { }\n" +
            "    return row;\n" +
            "  }\n" +
            "  // ONE tap per row: scroll it into view, then press exactly where the amount is on screen\n" +
            "  function openRow(r) {\n" +
            "    var row = rowOf(r.el);\n" +
            "    var t = amountEl(row);\n" +
            "    try { if (t.scrollIntoView) t.scrollIntoView({ block: 'center' }); } catch (e) { }\n" +
            "    var x = 0, y = 0, el = t;\n" +
            "    try {\n" +
            "      var b = t.getBoundingClientRect();\n" +
            "      x = b.left + Math.min(b.width / 2, 30); y = b.top + b.height / 2;\n" +
            "      var hit = document.elementFromPoint(x, y);\n" +
            "      if (hit && row.contains(hit)) el = hit;\n" +
            "    } catch (e) { }\n" +
            "    auto.lastTap = (el.tagName || '?') + (el.className && typeof el.className === 'string' ? '.' + el.className.split(' ')[0] : '');\n" +
            "    var useNative = !!(BR && BR.tap) && (auto.fails % 2 === 0);   // real touch first, JS events on odd tries\n" +
            "    auto.lastTap = (useNative ? 'native ' : 'js ') + auto.lastTap;\n" +
            "    if (useNative) {\n" +
            "      try { nativeTap(x, y); } catch (e) { fireTap(el, x, y); }\n" +
            "    } else {\n" +
            "      fireTap(el, x, y);\n" +
            "    }\n" +
            "  }\n" +
            "\n" +
            "  // The page's own back arrow (small icon at the top left): keeps the filter, unlike history.back()\n" +
            "  function findBackArrow() {\n" +
            "    var best = null, bestArea = 1e9, seen = [];\n" +
            "    for (var y = 6; y <= 130; y += 8) {\n" +
            "      for (var x = 6; x <= 110; x += 8) {\n" +
            "        var el = document.elementFromPoint(x, y);\n" +
            "        if (!el || seen.indexOf(el) >= 0) continue;\n" +
            "        seen.push(el);\n" +
            "        var r = el.getBoundingClientRect();\n" +
            "        if (r.width < 12 || r.height < 12 || r.width > 80 || r.height > 80) continue;\n" +
            "        if (((el.textContent || '').trim()).length > 3) continue;   // icon only, no words\n" +
            "        var area = r.width * r.height;\n" +
            "        if (area < bestArea) { bestArea = area; best = { el: el, x: r.left + r.width / 2, y: r.top + r.height / 2 }; }\n" +
            "      }\n" +
            "    }\n" +
            "    return best;\n" +
            "  }\n" +
            "  function goBack(w) {\n" +
            "    var c = null;\n" +
            "    try { c = findBackArrow(); } catch (e) { }\n" +
            "    if (c) {\n" +
            "      w.how = 'arrow'; w.diag = (c.el.tagName || '?') + '@' + Math.round(c.x) + ',' + Math.round(c.y);\n" +
            "      try {\n" +
            "        if (BR && BR.tap) nativeTap(c.x, c.y);\n" +
            "        else fireTap(c.el, c.x, c.y);\n" +
            "        return;\n" +
            "      } catch (e) { }\n" +
            "    }\n" +
            "    w.how = 'history';\n" +
            "    try { history.back(); } catch (e) { }\n" +
            "  }\n" +
            "\n" +
            "  // ── the bar above every row: THIS payment's own comment and amount ──\n" +
            "  function setBadge(anchor, id) {\n" +
            "    var row = rowOf(anchor);\n" +
            "    var key = keyOf(id);\n" +
            "    var info = key ? cache[key] : null;\n" +
            "    var amount = rowAmount(row) || (info && info.amount) || '';\n" +
            "    var badge = row.previousElementSibling;\n" +
            "    if (!badge || !badge.classList || !badge.classList.contains('gsc-badge')) {\n" +
            "      badge = document.createElement('div');\n" +
            "      badge.className = 'gsc-badge';\n" +
            "      badge.style.cssText = 'display:flex;justify-content:space-between;align-items:center;gap:12px;'\n" +
            "        + 'margin:10px 0 6px;padding:10px 12px;border-left:5px solid #00a884;'\n" +
            "        + 'background:rgba(0,168,132,.20);border-radius:6px;color:#e9edef;word-break:break-all;';\n" +
            "      var l = document.createElement('span'), r = document.createElement('span');\n" +
            "      l.style.cssText = 'font-size:17px;font-weight:700;';\n" +
            "      r.style.cssText = 'font-size:17px;font-weight:700;white-space:nowrap;';\n" +
            "      badge.appendChild(l); badge.appendChild(r);\n" +
            "      row.insertAdjacentElement('beforebegin', badge);\n" +
            "    }\n" +
            "    var left;\n" +
            "    if (info && info.checked) left = ZW + 'Comment: ' + (info.comment || 'none');\n" +
            "    else if (key && auto.tried[key] && !(auto.wait && auto.wait.key === key))\n" +
            "      left = ZW + 'Comment: — (could not open, tap to view)';   // tried once, skipped\n" +
            "    else left = ZW + (auto.stopped ? 'Comment: — (open once to load)' : 'Comment: loading…');\n" +
            "    if (badge.children[0].textContent !== left) badge.children[0].textContent = left;\n" +
            "    if (badge.children[1].textContent !== amount) badge.children[1].textContent = amount;\n" +
            "    badge.style.opacity = (info && info.checked) ? '1' : '0.7';\n" +
            "  }\n" +
            "\n" +
            "  function setStatus(t) {\n" +
            "    if (!document.body) return;\n" +
            "    var s = document.getElementById('gsc-status');\n" +
            "    if (!s) {\n" +
            "      s = document.createElement('div');\n" +
            "      s.id = 'gsc-status';\n" +
            "      s.style.cssText = 'position:fixed;left:8px;bottom:8px;z-index:2147483647;padding:4px 10px;'\n" +
            "        + 'background:rgba(0,0,0,.75);color:#9fe3d1;font:12px sans-serif;border-radius:12px;pointer-events:none;';\n" +
            "      document.body.appendChild(s);\n" +
            "    }\n" +
            "    if (s.textContent !== t) s.textContent = t;\n" +
            "  }\n" +
            "\n" +
            "  function annotate(rows) { rows.forEach(function (r) { setBadge(r.el, r.id); }); }\n" +
            "\n" +
            "  // ── open each payment not read yet, read its comment, upload it, come back ──\n" +
            "  var lastTouch = 0;\n" +
            "  ['touchstart', 'touchmove', 'wheel', 'mousedown'].forEach(function (ev) {\n" +
            "    document.addEventListener(ev, function () { lastTouch = Date.now(); }, { passive: true, capture: true });\n" +
            "  });\n" +
            "\n" +
            "  function readOne(w, d) {\n" +
            "    finish(w.key, d, w.amount);\n" +
            "    auto.last = w.key + ': ' + (d.comment || 'none');\n" +
            "    w.phase = 'back'; w.at = Date.now();\n" +
            "    goBack(w);\n" +
            "  }\n" +
            "\n" +
            "  // The list only shows new payments after it is reloaded, so reload it by itself when idle\n" +
            "  var startedAt = Date.now();\n" +
            "  var REFRESH_MS = 20000;\n" +
            "  function maybeRefresh(now) {\n" +
            "    if (auto.wait || isDetailPage()) return;\n" +
            "    if (!/transactions/i.test(location.pathname)) return;                 // only on the Transactions page\n" +
            "    if (now - startedAt < REFRESH_MS || now - lastTouch < 10000) return;  // not while you are using it\n" +
            "    try { location.reload(); } catch (e) { }\n" +
            "  }\n" +
            "\n" +
            "  function stop(msg) { auto.stopped = true; auto.wait = null; setStatus(msg); schedule(); }\n" +
            "\n" +
            "  function step() {\n" +
            "    if (!document.body) return;\n" +
            "    var now = Date.now();\n" +
            "    if (auto.stopped) { maybeRefresh(now); return; }   // a refresh also gives it a fresh start\n" +
            "    var rows = findRows();\n" +
            "\n" +
            "    if (auto.wait) {\n" +
            "      var w = auto.wait;\n" +
            "      if (w.phase === 'open') {\n" +
            "        if (looksLikeDetail()) {\n" +
            "          if (!w.seenAt) w.seenAt = now;\n" +
            "          var d = readDetail();\n" +
            "          var isThis = norm(bodyText()).toLowerCase().indexOf(w.key) >= 0;   // screen shows THIS payment's id\n" +
            "          var hasOther = /Other Details/i.test(bodyText());                    // the section that holds Comment\n" +
            "          if (hasOther && !w.otherAt) w.otherAt = now;\n" +
            "          if (d.comment !== null && isThis) {\n" +
            "            // its Comment row is there: read it at once\n" +
            "            readOne(w, d);\n" +
            "          } else if (w.otherAt && now - w.otherAt > 2000) {\n" +
            "            // the whole details screen has loaded and still has no Comment row: no comment\n" +
            "            readOne(w, d);\n" +
            "          } else if (now - w.seenAt > 8000) {\n" +
            "            // never finished loading (a new payment can be slow): do not decide \"none\" yet,\n" +
            "            // try again after the next refresh; after 3 tries give up and call it none\n" +
            "            var tries = ((cache[w.key] && cache[w.key].tries) || 0) + 1;\n" +
            "            if (tries >= 3) readOne(w, d);\n" +
            "            else {\n" +
            "              cache[w.key] = { comment: '', amount: '', checked: false, sent: false, tries: tries };\n" +
            "              save();\n" +
            "              w.phase = 'back'; w.at = now;\n" +
            "              goBack(w);\n" +
            "            }\n" +
            "          }\n" +
            "        } else if (now - w.at > 8000) {                      // did not open: skip this row, no retry\n" +
            "          auto.wait = null;\n" +
            "          if (++auto.fails >= 3) stop('Notes: could not open payments (tapped ' + auto.lastTap + ', page ' + (location.href === auto.listUrl ? 'did not change' : 'changed') + ')');\n" +
            "        }\n" +
            "      } else if (w.phase === 'back') {\n" +
            "        if (rows.length > 0 && !isDetailPage()) { auto.wait = null; auto.fails = 0; schedule(); }\n" +
            "        // Only ONE back action per payment; repeat it once if the detail screen is still showing after 4s\n" +
            "        else if (now - w.at > 4000 && !w.retried && isDetailPage()) { w.retried = true; goBack(w); }\n" +
            "        else if (now - w.at > 20000) stop('Notes: could not return to the list (' + w.how + ' ' + (w.diag || '') + ')');\n" +
            "      }\n" +
            "      return;\n" +
            "    }\n" +
            "\n" +
            "    if (rows.length === 0) { maybeRefresh(now); return; }\n" +
            "    if (!auto.listUrl) auto.listUrl = location.href;\n" +
            "    var known = 0, pending = [];\n" +
            "    rows.forEach(function (r) {\n" +
            "      var k = keyOf(r.id);\n" +
            "      if (k && cache[k] && cache[k].checked) known++;\n" +
            "      else if (k && !auto.tried[k]) pending.push(r);\n" +
            "    });\n" +
            "    setStatus('Notes: ' + known + '/' + rows.length + (pending.length ? ' loading…' : ' ✓')\n" +
            "      + (auto.last ? '  ·  ' + auto.last.slice(0, 36) : ''));\n" +
            "    if (!pending.length) { maybeRefresh(now); return; }\n" +
            "    if (now - lastTouch < 2500) return;\n" +
            "\n" +
            "    if (isDetailPage()) return;                           // a payment is already open (you opened it)\n" +
            "    var r = pending[0], k = keyOf(r.id);\n" +
            "    auto.tried[k] = true;\n" +
            "    auto.wait = { phase: 'open', at: now, key: k, amount: rowAmount(rowOf(r.el)) };\n" +
            "    try { openRow(r); } catch (e) { auto.wait = null; }\n" +
            "  }\n" +
            "\n" +
            "  // ── run ───────────────────────────────────────────────────────────\n" +
            "  var timer = null;\n" +
            "  function tick() {\n" +
            "    timer = null;\n" +
            "    try {\n" +
            "      if (!document.body) return;\n" +
            "      scrapeDetail();\n" +
            "      annotate(findRows());\n" +
            "    } catch (e) { }\n" +
            "  }\n" +
            "  function schedule() { if (!timer) timer = setTimeout(tick, 300); }\n" +
            "\n" +
            "  try { new MutationObserver(schedule).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) { }\n" +
            "  setInterval(tick, 2000);\n" +
            "  setInterval(function () { try { step(); } catch (e) { } }, 250);\n" +
            "  schedule();\n" +
            "  window.__gscDebug = { cache: cache, auto: auto };\n" +
            "})();\n";
}