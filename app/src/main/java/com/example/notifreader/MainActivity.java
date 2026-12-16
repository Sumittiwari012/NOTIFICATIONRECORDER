package com.example.notifreader;

import android.Manifest;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_NOTIF_PERM = 1;   // POST_NOTIFICATIONS (Android 13+)
    private static final int REQ_MIC = 2;          // RECORD_AUDIO, for voice messages on the website
    private static final int REQ_FILE = 3;         // the website's own file/attach picker

    // TODO: set this to the customer-facing site this app should open.
    // Must be https. Only this host (and the two hosts below) load inside the WebView;
    // everything else (wa.me, maps, tel:, ...) opens in its own app instead.
    private static final String WEBSITE_URL = "https://example.com/";

    // The Paytm merchant dashboard's transaction list, reachable from the Website
    // tab with its own button. Logging in there happens the normal way (OTP/
    // password on Paytm's own page); this app does not touch Paytm credentials.
    private static final String PAYTM_TX_URL = "https://dashboard.paytm.com/next/transactions";

    private TableLayout table;       // received UPI payments
    private TextView heading;        // "Payments (n)"

    // "All notifications" section
    private LinearLayout paymentsPane, allPane;
    private LinearLayout allList;
    private TextView allHeading;
    private boolean showAll = false;
    private final Set<Long> expanded = new HashSet<>();   // cards whose details are open

    // "Website" section
    private LinearLayout webPane;
    private WebView web;
    private String websiteHost;
    private String paytmHost;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingMic;

    // Layout pieces that shrink/hide so the Website section gets the screen
    private LinearLayout rootView, topButtons, tabsRow;
    private Button fullBtn;
    private boolean webFull = false;
    private String notesJs;   // PaytmNotesScript: shows note + amount on every Paytm row

    private static final int TAB_PAY = 0, TAB_ALL = 1, TAB_WEB = 2;
    private int currentTab = TAB_PAY;
    private Button tabPay, tabAll, tabWeb;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Not logged in: go to the login screen first
        if (SecureStore.get(this, "cid") == null) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        // On Android 13+ the "running" notification needs this permission
        askPermissions();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);
        rootView = root;

        Button grant = new Button(this);
        grant.setText("Grant notification access");
        grant.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));

        Button battery = new Button(this);
        battery.setText("Turn off battery restrictions");
        battery.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()))));

        Button logout = new Button(this);
        logout.setText("Log out");
        logout.setOnClickListener(v -> {
            AllNotificationLog.clear();   // the all-notifications copy never outlives the login
            SecureStore.clearAll(this);
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });

        // ── tabs ──
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(0, 24, 0, 0);
        tabPay = new Button(this);
        tabPay.setText("Payments");
        tabPay.setOnClickListener(v -> showTab(TAB_PAY));
        tabAll = new Button(this);
        tabAll.setText("All notifications");
        tabAll.setOnClickListener(v -> showTab(TAB_ALL));
        tabWeb = new Button(this);
        tabWeb.setText("Website");
        tabWeb.setOnClickListener(v -> showTab(TAB_WEB));
        tabs.addView(tabPay, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabAll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabWeb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabsRow = tabs;
        for (Button b : new Button[]{tabPay, tabAll, tabWeb}) {
            b.setTextSize(12f);
            b.setSingleLine(true);   // no more "NOTIFICATI / ONS" wrapping
        }

        // ── section 1: received UPI payments ──
        heading = new TextView(this);
        heading.setTextSize(18f);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setPadding(0, 32, 0, 0);

        table = new TableLayout(this);
        table.setStretchAllColumns(true);
        table.setPadding(0, 24, 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(table);

        paymentsPane = new LinearLayout(this);
        paymentsPane.setOrientation(LinearLayout.VERTICAL);
        paymentsPane.addView(heading);
        paymentsPane.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ── section 2: every notification, with all its data ──
        allHeading = new TextView(this);
        allHeading.setTextSize(18f);
        allHeading.setTypeface(null, Typeface.BOLD);

        Button clear = new Button(this);
        clear.setText("Clear");
        clear.setOnClickListener(v -> {
            expanded.clear();
            AllNotificationLog.clear();
        });

        LinearLayout allHead = new LinearLayout(this);
        allHead.setOrientation(LinearLayout.HORIZONTAL);
        allHead.setPadding(0, 32, 0, 0);
        TextView spacer = allHeading;
        allHead.addView(spacer, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        allHead.addView(clear);

        TextView allHint = new TextView(this);
        allHint.setText("Every notification from every app, kept in memory only (never uploaded). "
                + "Tap a card to see all its data.");
        allHint.setTextSize(12f);
        allHint.setAlpha(0.7f);
        allHint.setPadding(0, 0, 0, 8);

        allList = new LinearLayout(this);
        allList.setOrientation(LinearLayout.VERTICAL);
        ScrollView allScroll = new ScrollView(this);
        allScroll.addView(allList);

        allPane = new LinearLayout(this);
        allPane.setOrientation(LinearLayout.VERTICAL);
        allPane.addView(allHead);
        allPane.addView(allHint);
        allPane.addView(allScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ── section 3: the website ──
        webPane = new LinearLayout(this);
        webPane.setOrientation(LinearLayout.VERTICAL);
        webPane.addView(buildWebsitePane(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        topButtons = new LinearLayout(this);
        topButtons.setOrientation(LinearLayout.VERTICAL);
        topButtons.addView(grant);
        topButtons.addView(battery);
        topButtons.addView(logout);

        root.addView(topButtons);
        root.addView(tabs);
        root.addView(paymentsPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(allPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(webPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        NotificationLog.onChange = () -> runOnUiThread(this::render);
        AllNotificationLog.onChange = () -> runOnUiThread(this::renderAll);

        // The server's answer for each uploaded payment: just redraw
        ApiClient.setTxListener((status, body) -> render());

        showTab(TAB_PAY);
    }

    private void askPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERM);
        }
    }

    private void showTab(int tab) {
        currentTab = tab;
        paymentsPane.setVisibility(tab == TAB_PAY ? View.VISIBLE : View.GONE);
        allPane.setVisibility(tab == TAB_ALL ? View.VISIBLE : View.GONE);
        webPane.setVisibility(tab == TAB_WEB ? View.VISIBLE : View.GONE);
        tabPay.setEnabled(tab != TAB_PAY);   // the selected tab looks disabled
        tabAll.setEnabled(tab != TAB_ALL);
        tabWeb.setEnabled(tab != TAB_WEB);
        showAll = (tab == TAB_ALL);
        applyLayout();
        render();
        renderAll();
    }

    // On the Website tab the three setup buttons are hidden and the padding is
    // trimmed, so the page gets most of the screen. "Full screen" also hides the tabs.
    private void applyLayout() {
        boolean web = currentTab == TAB_WEB;
        topButtons.setVisibility(web ? View.GONE : View.VISIBLE);
        tabsRow.setVisibility(web && webFull ? View.GONE : View.VISIBLE);
        if (web) rootView.setPadding(16, 16, 16, 16);
        else rootView.setPadding(48, 96, 48, 48);
        if (fullBtn != null) fullBtn.setText(webFull ? "Exit full screen" : "Full screen");
    }

    private boolean isPaytmUrl(String url) {
        String h = url == null ? null : Uri.parse(url).getHost();
        return h != null && (h.equals("paytm.com") || h.endsWith(".paytm.com"));
    }

    private void injectNotes(WebView v, String url) {
        if (notesJs != null && isPaytmUrl(url)) v.evaluateJavascript(notesJs, null);
    }

    // ── "Website" ─────────────────────────────────────────────────────

    @SuppressWarnings("SetJavaScriptEnabled")
    private View buildWebsitePane() {
        websiteHost = Uri.parse(WEBSITE_URL).getHost();
        paytmHost = Uri.parse(PAYTM_TX_URL).getHost();
        // Same backend the app's own API calls go to, so links to it (e.g. a
        // payment confirmation page) open inside the app too, not in Chrome.
        String apiHost = Uri.parse(ApiClient.BASE_URL).getHost();

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // localStorage = the site's own saved login
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportZoom(true);                // pinch to zoom if the text is small
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        notesJs = PaytmNotesScript.JS;
        // Lets the Paytm notes script press a row with a real touch (the page ignores
        // touches made from JavaScript). Only acts while a Paytm page is on screen.
        web.addJavascriptInterface(new Object() {
            @android.webkit.JavascriptInterface
            public void tap(final double x, final double y) {
                runOnUiThread(() -> {
                    if (web == null || currentTab != TAB_WEB || web.getWidth() == 0) return;
                    if (!isPaytmUrl(web.getUrl())) return;
                    final float fx = (float) x, fy = (float) y;
                    if (fx < 0 || fy < 0 || fx > web.getWidth() || fy > web.getHeight()) return;
                    final long t = android.os.SystemClock.uptimeMillis();
                    android.view.MotionEvent down = android.view.MotionEvent.obtain(
                            t, t, android.view.MotionEvent.ACTION_DOWN, fx, fy, 0);
                    down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                    web.dispatchTouchEvent(down);
                    down.recycle();
                    web.postDelayed(() -> {
                        if (web == null) return;
                        android.view.MotionEvent up = android.view.MotionEvent.obtain(
                                t, android.os.SystemClock.uptimeMillis(),
                                android.view.MotionEvent.ACTION_UP, fx, fy, 0);
                        up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        web.dispatchTouchEvent(up);
                        up.recycle();
                    }, 60);
                });
            }
        }, "GscBridge");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String h = u.getHost();
                boolean isPaytm = h != null && (h.equals(paytmHost) || h.equals("paytm.com") || h.endsWith(".paytm.com"));
                if ("https".equals(u.getScheme()) && h != null
                        && (h.equals(websiteHost) || h.equals(apiHost) || isPaytm)) {
                    return false;
                }
                // wa.me (call buttons), maps, tel: ... open in the right app
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }

            // Paytm pages: add the note + amount badges. Injected at several points of
            // the page load because the transaction list can arrive at any of them.
            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                super.onPageStarted(v, url, icon);
                injectNotes(v, url);
            }

            @Override
            public void onPageCommitVisible(WebView v, String url) {
                super.onPageCommitVisible(v, url);
                injectNotes(v, url);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                injectNotes(v, url);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                            + "<body style='font-family:sans-serif;text-align:center;padding:48px 24px;color:#111b21'>"
                            + "<h2>No connection</h2><p style='color:#667781'>Check your internet and try again.</p>"
                            + "<button style='background:#00a884;color:#fff;border:0;border-radius:24px;padding:12px 28px;font-size:16px' "
                            + "onclick=\"location.href='" + WEBSITE_URL + "'\">Retry</button></body></html>";
                    v.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            // Voice messages: the page asks for the microphone
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                boolean audio = false;
                for (String r : req.getResources()) if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) audio = true;
                if (!audio) { req.deny(); return; }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                } else {
                    pendingMic = req;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                }
            }

            // Attach button
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(p.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        // Documents (invoices, PDFs) are saved to the Downloads folder
        web.setDownloadListener((url, ua, cd, mime, len) -> {
            try {
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                String name = URLUtil.guessFileName(url, cd, mime);
                r.setMimeType(mime);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Download failed", Toast.LENGTH_SHORT).show();
            }
        });

        web.loadUrl(WEBSITE_URL);

        Button home = new Button(this);
        home.setText("Home");
        home.setOnClickListener(v -> web.loadUrl(WEBSITE_URL));

        Button tx = new Button(this);
        tx.setText("Transactions");
        tx.setOnClickListener(v -> web.loadUrl(PAYTM_TX_URL));

        fullBtn = new Button(this);
        fullBtn.setText("Full screen");
        fullBtn.setOnClickListener(v -> { webFull = !webFull; applyLayout(); });

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        for (Button b : new Button[]{home, tx, fullBtn}) {
            b.setTextSize(12f);
            b.setSingleLine(true);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            nav.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.addView(nav);
        container.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return container;
    }

    private TextView cell(String text, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14f);
        tv.setPadding(8, 12, 8, 4);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        return tv;
    }

    private void render() {
        heading.setText("Payments (" + NotificationLog.items.size() + ")");
        table.removeAllViews();

        // Source | Name | Amount | Note
        TableRow header = new TableRow(this);
        header.addView(cell("Source", true));
        header.addView(cell("Name", true));
        header.addView(cell("Amount", true));
        header.addView(cell("Note", true));
        table.addView(header);

        if (NotificationLog.items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No UPI payments recorded yet.");
            empty.setPadding(8, 24, 8, 8);
            table.addView(empty);
            return;
        }

        for (NotificationLog.Entry e : NotificationLog.items) {
            TableRow row = new TableRow(this);
            row.addView(cell(e.source, false));
            row.addView(cell(e.name.isEmpty() ? "-" : e.name, false));
            row.addView(cell(e.amount, true));
            row.addView(cell(e.note.isEmpty() ? "-" : e.note, false));
            table.addView(row);

            TableRow timeRow = new TableRow(this);
            TextView time = new TextView(this);
            time.setText(e.time);
            time.setTextSize(12f);
            time.setAlpha(0.6f);
            time.setPadding(8, 0, 8, 20);
            TableRow.LayoutParams lp = new TableRow.LayoutParams();
            lp.span = 4;
            time.setLayoutParams(lp);
            timeRow.addView(time);
            table.addView(timeRow);
        }
    }

    // ── "All notifications" ──────────────────────────────────────────

    private void renderAll() {
        List<AllNotificationLog.Entry> list = AllNotificationLog.snapshot();
        tabAll.setText("All (" + list.size() + ")");
        if (!showAll) return;   // only draw it while it is on screen

        allHeading.setText("All notifications (" + list.size() + ")");
        allList.removeAllViews();

        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Nothing captured yet. Make sure notification access is granted; "
                    + "new notifications will appear here as they arrive.");
            empty.setPadding(8, 24, 8, 8);
            allList.addView(empty);
            return;
        }
        for (AllNotificationLog.Entry e : list) allList.addView(buildCard(e));
    }

    private TextView label(String text, float size, boolean bold, float alpha) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        tv.setAlpha(alpha);
        return tv;
    }

    private View buildCard(AllNotificationLog.Entry e) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(24, 20, 24, 20);
        card.setBackgroundColor(0x14808080);   // faint grey, fine on light and dark themes
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = 16;
        card.setLayoutParams(clp);

        card.addView(label(e.app + "  \u00B7  " + e.time, 12f, true, 0.7f));
        if (!e.title.isEmpty()) card.addView(label(e.title, 15f, true, 1f));

        boolean open = expanded.contains(e.seq);

        TextView body = label(e.text.isEmpty() ? "(no text)" : e.text, 14f, false, 1f);
        if (!open) {
            body.setMaxLines(4);
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        card.addView(body);

        if (!e.removed.isEmpty()) {
            card.addView(label("Removed: " + e.removed, 11f, false, 0.6f));
        }

        TextView toggle = label(open ? "\u25B4 Hide details" : "\u25BE Show all details", 12f, true, 0.8f);
        toggle.setPadding(0, 12, 0, 0);
        card.addView(toggle);

        TextView details = new TextView(this);
        details.setText(e.details);
        details.setTextSize(11f);
        details.setTypeface(Typeface.MONOSPACE);
        details.setTextIsSelectable(true);
        details.setPadding(0, 8, 0, 0);
        details.setVisibility(open ? View.VISIBLE : View.GONE);
        card.addView(details);

        TextView copy = label("Copy details", 12f, true, 0.8f);
        copy.setPadding(0, 12, 0, 0);
        copy.setVisibility(open ? View.VISIBLE : View.GONE);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("notification", e.details));
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
            }
        });
        card.addView(copy);

        // Tapping the card or the toggle opens and closes the details
        View.OnClickListener flip = v -> {
            boolean nowOpen = details.getVisibility() != View.VISIBLE;
            if (nowOpen) expanded.add(e.seq); else expanded.remove(e.seq);
            details.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
            copy.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
            toggle.setText(nowOpen ? "\u25B4 Hide details" : "\u25BE Show all details");
            if (nowOpen) {
                body.setMaxLines(Integer.MAX_VALUE);
                body.setEllipsize(null);
            } else {
                body.setMaxLines(4);
                body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
        };
        card.setOnClickListener(flip);
        toggle.setOnClickListener(flip);
        return card;
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        } else {
            super.onActivityResult(code, result, data);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_MIC && pendingMic != null) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                pendingMic.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            } else {
                pendingMic.deny();
            }
            pendingMic = null;
        } else {
            super.onRequestPermissionsResult(code, perms, res);
        }
    }

    @Override
    public void onBackPressed() {
        if (currentTab == TAB_WEB && web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        if (web != null) {
            CookieManager.getInstance().flush();   // make sure cookies are written to disk
            web.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        ApiClient.flushPending(this);   // retry any uploads that failed earlier
        if (table != null) render();    // the service may have saved new ones meanwhile
        if (allList != null) renderAll();
    }

    @Override
    protected void onDestroy() {
        NotificationLog.onChange = null;
        AllNotificationLog.onChange = null;
        ApiClient.setTxListener(null);
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
