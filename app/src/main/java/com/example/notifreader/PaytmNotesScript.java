package com.example.notifreader;

/**
 * JavaScript injected into Paytm dashboard pages inside the Website tab's WebView.
 * It shows the transaction comment (GSC...) and amount above every row of the
 * Transactions list. Each payment without a known comment is opened ONCE: the comment
 * is read as soon as it shows (or the payment is skipped if it has none), then it goes back.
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
            "  var ZW = '\\u200B';   // invisible prefix: our bar's text must never match Paytm's own \"Comment:\" label\n" +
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
            "  var ID_RE = /^[*\\u2022]*(?=[A-Za-z0-9]*\\d)[A-Za-z0-9]{5,}$/;      // masked id such as *****923313\n" +
            "  function valueWhere(ls, labelRe, test) {\n" +
            "    for (var i = 0; i < ls.length; i++) {\n" +
            "      if (!labelRe.test(ls[i])) continue;\n" +
            "      var rest = ls[i].replace(labelRe, '').replace(/\\s*Copy\\s*$/i, '').trim();\n" +
            "      var next = (ls[i + 1] || '').replace(/\\s*Copy\\s*$/i, '').trim();\n" +
            "      if (rest && test(rest)) return rest;\n" +
            "      if (!rest && next && test(next)) return next;\n" +
            "    }\n" +
            "    return '';\n" +
            "  }\n" +
            "  // tolerant: any mask characters are fine, it only needs 5+ letters/digits and a digit\n" +
            "  function idOk(v) { return v.length <= 40 && /\\d/.test(v) && norm(v).length >= 5 && !/\\s/.test(v.replace(/[^A-Za-z0-9]+/g, '')); }\n" +
            "  function idAfter(ls, labelRe) { return valueWhere(ls, labelRe, idOk); }\n" +
            "  // Looks like a payment's details screen even if the id line cannot be parsed\n" +
            "  function looksLikeDetail() {\n" +
            "    var t = bodyText();\n" +
            "    return /Payment Option|Settlement Details|Other Details|Payment Details|Amount Details/i.test(t) || !!commentOnPage();\n" +
            "  }\n" +
            "  function commentOnPage() {\n" +
            "    var m = bodyText().match(/Comment\\s*:?\\s*(GSC[A-Za-z0-9._\\/\\-]*)/i);\n" +
            "    return m ? cleanNote(m[1]) : '';\n" +
            "  }\n" +
            "\n" +
            "  // A payment's detail screen = a \"Transaction ID\" line followed by an id-looking value\n" +
            "  // (contains digits, no spaces). A search filter that merely says \"Transaction ID\" does not count.\n" +
            "  function isDetailPage() {\n" +
            "    return !!document.body && looksLikeDetail();\n" +
            "  }\n" +
            "\n" +
            "  // What the open details screen says right now (null if it is not a details screen yet)\n" +
            "  function readDetail() {\n" +
            "    var ls = pageLines();\n" +
            "    var ids = [];\n" +
            "    [/^Transaction ID\\s*:?/i, /^Order ID\\s*:?/i].forEach(function (re) {\n" +
            "      var v = idAfter(ls, re);\n" +
            "      if (v) ids.push(v);\n" +
            "    });\n" +
            "    if (!idAfter(ls, /^Transaction ID\\s*:?/i)) return null;      // not a payment details screen\n" +
            "    var c = valueWhere(ls, /^Comment\\s*:?/i, function (v) { return NOTE_RE.test(v); });\n" +
            "    var m = c && c.match(NOTE_RE);\n" +
            "    var amt = valueAfter(ls, /^Payment Amount\\s*:?/i) || valueAfter(ls, /^Settled Amount\\s*:?/i);\n" +
            "    return { ids: ids, note: m ? cleanNote(m[0]) : '', amt: amt ? amt.replace(/\\s+/g, '') : '' };\n" +
            "  }\n" +
            "  // Saves a comment if the details screen shows one (used when you open a payment yourself)\n" +
            "  function scrapeDetail() {\n" +
            "    var d = readDetail();\n" +
            "    return d && d.note ? remember(d.ids, d.note, d.amt, true) : false;\n" +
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
            "  // The element that holds the amount (the \"₹1\" text), found even if \"₹\" and \"1\" are separate\n" +
            "  function amountEl(row) {\n" +
            "    try {\n" +
            "      var w = document.createTreeWalker(row, NodeFilter.SHOW_TEXT, null);\n" +
            "      var n;\n" +
            "      while ((n = w.nextNode())) if (n.nodeValue.indexOf(RUPEE) >= 0 && n.parentElement) return n.parentElement;\n" +
            "    } catch (e) { }\n" +
            "    return row;\n" +
            "  }\n" +
            "  // ONE tap per row: scroll it into view, then press exactly where the amount is on screen,\n" +
            "  // so whatever element really is under a finger there receives the tap (and its parents).\n" +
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
            "    // Real touch from the app (trusted event) on even tries; the JS-made events on odd tries / no bridge\n" +
            "    var useNative = !!(window.GscBridge && window.GscBridge.tap) && (auto.fails % 2 === 0);\n" +
            "    auto.lastTap = (useNative ? 'native ' : 'js ') + auto.lastTap;\n" +
            "    if (useNative) {\n" +
            "      try {\n" +
            "        var vv = window.visualViewport, sc = vv ? vv.scale : 1, dpr = window.devicePixelRatio || 1;\n" +
            "        var px = (x - (vv ? vv.offsetLeft : 0)) * sc * dpr, py = (y - (vv ? vv.offsetTop : 0)) * sc * dpr;\n" +
            "        window.GscBridge.tap(px, py);\n" +
            "      } catch (e) { fireTap(el, x, y); }\n" +
            "    } else {\n" +
            "      fireTap(el, x, y);\n" +
            "    }\n" +
            "  }\n" +
            "\n" +
            "  function setBadge(anchor, id) {\n" +
            "    var row = rowOf(anchor);\n" +
            "    var info = cache[keyOf(id)];\n" +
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
            "    if (info && info.note) left = ZW + 'Comment: ' + info.note;\n" +
            "    else if (info && info.checked) left = ZW + 'Comment: none';\n" +
            "    else if (auto.tried[keyOf(id)] && !(auto.wait && auto.wait.key === keyOf(id)))\n" +
            "      left = ZW + 'Comment: \\u2014 (could not open, tap to view)';   // tried once, skipped\n" +
            "    else left = ZW + (auto.stopped ? 'Comment: \\u2014 (open once to load)' : 'Comment: loading\\u2026');\n" +
            "    if (badge.children[0].textContent !== left) badge.children[0].textContent = left;\n" +
            "    if (badge.children[1].textContent !== amount) badge.children[1].textContent = amount;\n" +
            "    badge.style.opacity = (info && (info.note || info.checked)) ? '1' : '0.7';\n" +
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
            "  // Real touch through the app (falls back to JS events)\n" +
            "  function nativeTap(x, y) {\n" +
            "    var vv = window.visualViewport, sc = vv ? vv.scale : 1, dpr = window.devicePixelRatio || 1;\n" +
            "    window.GscBridge.tap((x - (vv ? vv.offsetLeft : 0)) * sc * dpr, (y - (vv ? vv.offsetTop : 0)) * sc * dpr);\n" +
            "  }\n" +
            "  // The page's own back arrow (small icon at the top left). Using it keeps the filter,\n" +
            "  // unlike history.back() which can land on the filter page.\n" +
            "  function findBackArrow() {\n" +
            "    // Probe the top-left corner of the screen and keep the smallest icon-sized element that is\n" +
            "    // really under the probe point (so what we press is what a finger would hit).\n" +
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
            "        if (window.GscBridge && window.GscBridge.tap) nativeTap(c.x, c.y);\n" +
            "        else fireTap(c.el, c.x, c.y);\n" +
            "        return;\n" +
            "      } catch (e) { }\n" +
            "    }\n" +
            "    w.how = 'history';\n" +
            "    try { history.back(); } catch (e) { }\n" +
            "  }\n" +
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
            "        var d = null;\n" +
            "        var shown = looksLikeDetail();\n" +
            "        // if the id line can't be parsed, use the id of the row that was tapped\n" +
            "        var dids = [w.key];\n" +
            "        var dnote = shown ? commentOnPage() : '';\n" +
            "        var damt = d ? d.amt : '';\n" +
            "        if (shown && dnote) {                                // comment is there: save it, leave at once\n" +
            "          remember(dids, dnote, damt, true);\n" +
            "          w.phase = 'back'; w.at = now;\n" +
            "          goBack(w);\n" +
            "        } else if (shown) {                                  // details open, no comment (yet)\n" +
            "          if (!w.seenAt) w.seenAt = now;\n" +
            "          if (now - w.seenAt > 1000) {                       // short look, then skip\n" +
            "            remember(dids, '', damt, true);                  // remembered as \"none\", not asked again\n" +
            "            w.phase = 'back'; w.at = now;\n" +
            "            goBack(w);\n" +
            "          }\n" +
            "        } else if (now - w.at > 8000) {                      // did not open: skip this row, no retry\n" +
            "          auto.wait = null;\n" +
            "          if (++auto.fails >= 3) stop('Notes: could not open payments (tapped ' + auto.lastTap + ', detail ' + looksLikeDetail() + ', page ' + (location.href === auto.listUrl ? 'did not change' : 'changed') + ')');\n" +
            "        }\n" +
            "      } else if (w.phase === 'back') {\n" +
            "        if (rows.length > 0 && !isDetailPage()) { auto.wait = null; auto.fails = 0; schedule(); }\n" +
            "        // Only ONE back action per payment. If the detail page is still showing after 4s the tap\n" +
            "        // itself missed, so repeat it once; never fall back to history.back() after the arrow\n" +
            "        // (that went a second step back, onto the filter page). Slow list loads just wait.\n" +
            "        else if (now - w.at > 4000 && !w.retried && isDetailPage()) { w.retried = true; goBack(w); }\n" +
            "        else if (now - w.at > 20000) stop('Notes: could not return to the list (' + w.how + ' ' + (w.diag || '') + ')');\n" +
            "      }\n" +
            "      return;\n" +
            "    }\n" +
            "\n" +
            "    if (rows.length === 0) return;\n" +
            "    if (!auto.listUrl) auto.listUrl = location.href;\n" +
            "    var known = 0, pending = [];\n" +
            "    rows.forEach(function (r) {\n" +
            "      var k = keyOf(r.id);\n" +
            "      if (cache[k]) known++;\n" +
            "      else if (k && !auto.tried[k]) pending.push(r);\n" +
            "    });\n" +
            "    setStatus('Notes: ' + known + '/' + rows.length + (pending.length ? ' loading\\u2026' : ' \\u2713'));\n" +
            "    if (!pending.length) return;\n" +
            "    if (now - lastTouch < 2500) return;\n" +
            "\n" +
            "    if (isDetailPage()) return;                           // a payment is already open (you opened it)\n" +
            "    var r = pending[0], k = keyOf(r.id);\n" +
            "    auto.tried[k] = true;\n" +
            "    auto.wait = { phase: 'open', at: now, key: k };\n" +
            "    try { openRow(r); } catch (e) { auto.wait = null; }\n" +
            "  }\n" +
            "\n" +
            "  // ── run ───────────────────────────────────────────────────────────\n" +
            "  var timer = null;\n" +
            "  function tick() {\n" +
            "    timer = null;\n" +
            "    try {\n" +
            "      if (!document.body) return;\n" +
            "      if (/Comment/i.test(document.body.textContent || '')) scrapeDetail();\n" +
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
