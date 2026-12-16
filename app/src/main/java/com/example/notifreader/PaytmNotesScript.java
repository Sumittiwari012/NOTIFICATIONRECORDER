package com.example.notifreader;

/**
 * JavaScript injected into Paytm dashboard pages inside the Website tab's WebView.
 * It shows the transaction note (GSC...) and amount on every row of the Transactions
 * list, opening each payment in the background to read its comment, then coming back.
 * Built into the app, so there is no separate file to place anywhere.
 */
final class PaytmNotesScript {
    private PaytmNotesScript() { }

    static final String JS =
            "(function () {\n" +
            "  if (window.__gscNotesInstalled) return;\n" +
            "  window.__gscNotesInstalled = true;\n" +
            "\n" +
            "  var STORE = '__gsc_notes_v2';\n" +
            "  var NOTE_RE = /GSC[A-Za-z0-9._\\/\\-]*/i;\n" +
            "  var RUPEE = '\\u20B9';\n" +
            "  var cache = {};\n" +
            "  try { cache = JSON.parse(localStorage.getItem(STORE) || '{}') || {}; } catch (e) { cache = {}; }\n" +
            "\n" +
            "  function save() {\n" +
            "    try {\n" +
            "      var keys = Object.keys(cache);\n" +
            "      if (keys.length > 800) keys.slice(0, keys.length - 800).forEach(function (k) { delete cache[k]; });\n" +
            "      localStorage.setItem(STORE, JSON.stringify(cache));\n" +
            "    } catch (e) { }\n" +
            "  }\n" +
            "  function cleanNote(s) { return String(s).replace(/[._\\/\\-]+$/, ''); }\n" +
            "  function norm(s) { return String(s).replace(/[^A-Za-z0-9]/g, ''); }\n" +
            "  function keyOf(id) { var n = norm(id); return n.length >= 5 ? n.slice(-5).toLowerCase() : null; }\n" +
            "\n" +
            "  // note = '' with checked=true means \"opened, this payment has no GSC note\"\n" +
            "  function remember(ids, note, amount, checked) {\n" +
            "    var changed = false;\n" +
            "    ids.forEach(function (id) {\n" +
            "      var k = keyOf(id);\n" +
            "      if (!k) return;\n" +
            "      var old = cache[k];\n" +
            "      if (old && old.note && !note) return;               // never replace a real note with \"none\"\n" +
            "      var rec = { note: note || '', amount: amount || (old && old.amount) || '', checked: !!(note || checked) };\n" +
            "      if (!old || old.note !== rec.note || old.amount !== rec.amount || old.checked !== rec.checked) {\n" +
            "        cache[k] = rec; changed = true;\n" +
            "      }\n" +
            "    });\n" +
            "    if (changed) save();\n" +
            "    return changed;\n" +
            "  }\n" +
            "\n" +
            "  // ── A. learn from Paytm's own JSON responses ──────────────────────\n" +
            "  function idsOf(o) {\n" +
            "    var out = [];\n" +
            "    Object.keys(o).forEach(function (k) {\n" +
            "      var v = o[k];\n" +
            "      if ((typeof v === 'string' || typeof v === 'number') && /txn|trans|order|rrn|utr|ref|^id$/i.test(k)) {\n" +
            "        var s = norm(v);\n" +
            "        if (s.length >= 6) out.push(s);\n" +
            "      }\n" +
            "    });\n" +
            "    return out;\n" +
            "  }\n" +
            "  function amountOf(o) {\n" +
            "    var a = '';\n" +
            "    Object.keys(o).forEach(function (k) {\n" +
            "      var v = o[k];\n" +
            "      if (!a && (typeof v === 'string' || typeof v === 'number') && /amount|amt/i.test(k) && /^[0-9.,]+$/.test(String(v)))\n" +
            "        a = RUPEE + v;\n" +
            "    });\n" +
            "    return a;\n" +
            "  }\n" +
            "  function attribute(chain, note) {\n" +
            "    for (var j = chain.length - 1; j >= 0 && j >= chain.length - 5; j--) {\n" +
            "      var o = chain[j];\n" +
            "      if (!o || Array.isArray(o)) continue;\n" +
            "      var ids = idsOf(o);\n" +
            "      if (ids.length) return remember(ids, note, amountOf(o), true);\n" +
            "    }\n" +
            "    return false;\n" +
            "  }\n" +
            "  function scanJson(root) {\n" +
            "    var visits = 0, changed = false;\n" +
            "    (function visit(node, chain, depth) {\n" +
            "      if (++visits > 30000 || depth > 14) return;\n" +
            "      if (typeof node === 'string') {\n" +
            "        var m = node.match(NOTE_RE);\n" +
            "        if (m && attribute(chain, cleanNote(m[0]))) changed = true;\n" +
            "        return;\n" +
            "      }\n" +
            "      if (node === null || typeof node !== 'object') return;\n" +
            "      var next = chain.concat([node]);\n" +
            "      Object.keys(node).forEach(function (k) { visit(node[k], next, depth + 1); });\n" +
            "    })(root, [], 0);\n" +
            "    if (changed) schedule();\n" +
            "  }\n" +
            "  function handleText(t) {\n" +
            "    if (!t || t.length > 5000000 || !/gsc/i.test(t)) return;\n" +
            "    try { scanJson(JSON.parse(t)); } catch (e) { }\n" +
            "  }\n" +
            "  var origFetch = window.fetch;\n" +
            "  if (origFetch) {\n" +
            "    window.fetch = function () {\n" +
            "      var p = origFetch.apply(this, arguments);\n" +
            "      try {\n" +
            "        p.then(function (r) {\n" +
            "          try { r.clone().text().then(handleText).catch(function () { }); } catch (e) { }\n" +
            "        }).catch(function () { });\n" +
            "      } catch (e) { }\n" +
            "      return p;\n" +
            "    };\n" +
            "  }\n" +
            "  var origSend = XMLHttpRequest.prototype.send;\n" +
            "  XMLHttpRequest.prototype.send = function () {\n" +
            "    this.addEventListener('load', function () {\n" +
            "      try {\n" +
            "        if (this.responseType === '' || this.responseType === 'text') handleText(this.responseText);\n" +
            "        else if (this.responseType === 'json' && this.response) scanJson(this.response);\n" +
            "      } catch (e) { }\n" +
            "    });\n" +
            "    return origSend.apply(this, arguments);\n" +
            "  };\n" +
            "\n" +
            "  // ── B. learn from the payment detail screen ───────────────────────\n" +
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
            "  function isDetailPage() { return document.body && /Transaction ID/i.test(document.body.textContent || ''); }\n" +
            "\n" +
            "  function scrapeDetail(markEmpty) {\n" +
            "    if (!isDetailPage()) return false;\n" +
            "    var ls = pageLines();\n" +
            "    var ids = [];\n" +
            "    [/^Transaction ID\\s*:?/i, /^Order ID\\s*:?/i].forEach(function (re) {\n" +
            "      var v = valueAfter(ls, re);\n" +
            "      if (v) ids.push(v);\n" +
            "    });\n" +
            "    if (!ids.length) return false;\n" +
            "    var c = valueAfter(ls, /^Comment\\s*:?/i);\n" +
            "    var m = c && c.match(NOTE_RE);\n" +
            "    var amt = valueAfter(ls, /^Payment Amount\\s*:?/i) || valueAfter(ls, /^Settled Amount\\s*:?/i);\n" +
            "    amt = amt ? amt.replace(/\\s+/g, '') : '';\n" +
            "    if (m) return remember(ids, cleanNote(m[0]), amt, true);\n" +
            "    if (markEmpty) return remember(ids, '', amt, true);\n" +
            "    return false;\n" +
            "  }\n" +
            "\n" +
            "  // ── C. rows of the Transactions list ──────────────────────────────\n" +
            "  var ROW_RE = /^Txn ID\\s*:?\\s*[*\\u2022\\s]*([A-Za-z0-9]+)\\s*(?:Copy)?$/i;\n" +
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
            "    for (var i = 0; i < 8 && row.parentElement; i++) {\n" +
            "      var p = row.parentElement;\n" +
            "      var tx = p.textContent || '';\n" +
            "      if ((tx.match(/Txn ID/gi) || []).length > 1) break;   // that is the whole list\n" +
            "      row = p;\n" +
            "      if (tx.indexOf(RUPEE) >= 0) break;\n" +
            "    }\n" +
            "    return row;\n" +
            "  }\n" +
            "  function rowAmount(row) {\n" +
            "    var m = (row.textContent || '').match(/\\u20B9\\s?[0-9][0-9,]*(?:\\.[0-9]+)?/);\n" +
            "    return m ? m[0].replace(/\\s+/g, '') : '';\n" +
            "  }\n" +
            "  function clickTarget(row) {\n" +
            "    var all = row.querySelectorAll('*');\n" +
            "    for (var i = 0; i < all.length; i++) {\n" +
            "      var t = (all[i].textContent || '').trim();\n" +
            "      if (/^\\u20B9\\s?[0-9][0-9,.]*$/.test(t) && !all[i].children.length) return all[i];\n" +
            "    }\n" +
            "    return row;\n" +
            "  }\n" +
            "\n" +
            "  var auto = { tried: {}, wait: null, fails: 0, stopped: false };\n" +
            "\n" +
            "  function setBadge(anchor, id) {\n" +
            "    var host = anchor.closest('div') || anchor;\n" +
            "    var info = cache[keyOf(id)];\n" +
            "    var amount = rowAmount(rowOf(anchor)) || (info && info.amount) || '';\n" +
            "    var badge = host.nextElementSibling;\n" +
            "    if (!badge || !badge.classList || !badge.classList.contains('gsc-badge')) {\n" +
            "      badge = document.createElement('div');\n" +
            "      badge.className = 'gsc-badge';\n" +
            "      badge.style.cssText = 'margin:8px 0;padding:10px 12px;border-left:5px solid #00a884;'\n" +
            "        + 'background:rgba(0,168,132,.18);border-radius:6px;font-size:16px;line-height:1.4;'\n" +
            "        + 'color:#e9edef;font-weight:700;word-break:break-all;';\n" +
            "      host.insertAdjacentElement('afterend', badge);\n" +
            "    }\n" +
            "    var text;\n" +
            "    if (info && info.note) text = 'Note: ' + info.note;\n" +
            "    else if (info && info.checked) text = 'Note: none';\n" +
            "    else text = auto.stopped ? 'Note: \\u2014 (open once to load)' : 'Note: loading\\u2026';\n" +
            "    if (amount) text += '   \\u2022   ' + amount;\n" +
            "    if (badge.textContent !== text) badge.textContent = text;\n" +
            "    badge.style.opacity = (info && info.note) ? '1' : '0.7';\n" +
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
            "  // ── D. open each payment that has no note yet, read it, come back ──\n" +
            "  var lastTouch = 0;\n" +
            "  ['touchstart', 'touchmove', 'wheel', 'mousedown'].forEach(function (ev) {\n" +
            "    document.addEventListener(ev, function () { lastTouch = Date.now(); }, { passive: true, capture: true });\n" +
            "  });\n" +
            "\n" +
            "  function stop(msg) { auto.stopped = true; auto.wait = null; setStatus(msg); schedule(); }\n" +
            "\n" +
            "  function step() {\n" +
            "    if (auto.stopped || !document.body) return;\n" +
            "    var rows = findRows();\n" +
            "    var now = Date.now();\n" +
            "\n" +
            "    if (auto.wait) {\n" +
            "      var w = auto.wait;\n" +
            "      if (w.phase === 'open') {\n" +
            "        if (isDetailPage()) {\n" +
            "          if (!w.seenAt) w.seenAt = now;\n" +
            "          if (now - w.seenAt > 800) {\n" +
            "            scrapeDetail(true);\n" +
            "            w.phase = 'back'; w.at = now;\n" +
            "            try { history.back(); } catch (e) { }\n" +
            "          }\n" +
            "        } else if (now - w.at > 6000) {\n" +
            "          auto.wait = null;\n" +
            "          if (++auto.fails >= 3) stop('Notes: could not open payments');\n" +
            "        }\n" +
            "      } else if (w.phase === 'back') {\n" +
            "        if (rows.length > 0 && !isDetailPage()) { auto.wait = null; auto.fails = 0; schedule(); }\n" +
            "        else if (now - w.at > 6000) stop('Notes: could not return to the list');\n" +
            "      }\n" +
            "      return;\n" +
            "    }\n" +
            "\n" +
            "    if (rows.length === 0 || isDetailPage()) return;\n" +
            "    var known = 0, pending = [];\n" +
            "    rows.forEach(function (r) {\n" +
            "      var k = keyOf(r.id);\n" +
            "      if (cache[k]) known++;\n" +
            "      else if (k && !auto.tried[k]) pending.push(r);\n" +
            "    });\n" +
            "    setStatus('Notes: ' + known + '/' + rows.length + (pending.length ? ' loading\\u2026' : ' \\u2713'));\n" +
            "    if (!pending.length || now - lastTouch < 2500) return;\n" +
            "\n" +
            "    var r = pending[0], k = keyOf(r.id);\n" +
            "    auto.tried[k] = true;\n" +
            "    auto.wait = { phase: 'open', at: now, key: k };\n" +
            "    try { clickTarget(rowOf(r.el)).click(); } catch (e) { auto.wait = null; }\n" +
            "  }\n" +
            "\n" +
            "  // ── run ───────────────────────────────────────────────────────────\n" +
            "  var timer = null;\n" +
            "  function tick() {\n" +
            "    timer = null;\n" +
            "    try {\n" +
            "      if (!document.body) return;\n" +
            "      if (/Comment/i.test(document.body.textContent || '')) scrapeDetail(false);\n" +
            "      annotate(findRows());\n" +
            "    } catch (e) { }\n" +
            "  }\n" +
            "  function schedule() { if (!timer) timer = setTimeout(tick, 300); }\n" +
            "\n" +
            "  try { new MutationObserver(schedule).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) { }\n" +
            "  setInterval(tick, 2000);\n" +
            "  setInterval(function () { try { step(); } catch (e) { } }, 1000);\n" +
            "  schedule();\n" +
            "  window.__gscDebug = { cache: cache, auto: auto };\n" +
            "})();\n" +
            "\n";
}
