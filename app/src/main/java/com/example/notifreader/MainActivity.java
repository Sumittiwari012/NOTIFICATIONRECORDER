package com.example.notifreader;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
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

    private TableLayout table;       // received UPI payments
    private TextView heading;        // "Payments (n)"

    // "All notifications" section
    private LinearLayout paymentsPane, allPane;
    private LinearLayout allList;
    private TextView allHeading;
    private Button tabPay, tabAll;
    private boolean showAll = false;
    private final Set<Long> expanded = new HashSet<>();   // cards whose details are open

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
        tabPay.setOnClickListener(v -> showTab(false));
        tabAll = new Button(this);
        tabAll.setText("All notifications");
        tabAll.setOnClickListener(v -> showTab(true));
        tabs.addView(tabPay, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabAll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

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

        root.addView(grant);
        root.addView(battery);
        root.addView(logout);
        root.addView(tabs);
        root.addView(paymentsPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(allPane, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        NotificationLog.onChange = () -> runOnUiThread(this::render);
        AllNotificationLog.onChange = () -> runOnUiThread(this::renderAll);

        // The server's answer for each uploaded payment: just redraw
        ApiClient.setTxListener((status, body) -> render());

        showTab(false);
    }

    private void askPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private void showTab(boolean all) {
        showAll = all;
        paymentsPane.setVisibility(all ? View.GONE : View.VISIBLE);
        allPane.setVisibility(all ? View.VISIBLE : View.GONE);
        tabPay.setEnabled(all);      // the selected tab looks disabled
        tabAll.setEnabled(!all);
        render();
        renderAll();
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
        tabAll.setText("All notifications (" + list.size() + ")");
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
    protected void onResume() {
        super.onResume();
        ApiClient.flushPending(this);   // retry any uploads that failed earlier
        if (table != null) render();    // the service may have saved new ones meanwhile
        if (allList != null) renderAll();
    }

    @Override
    protected void onDestroy() {
        NotificationLog.onChange = null;
        AllNotificationLog.onChange = null;
        ApiClient.setTxListener(null);
        super.onDestroy();
    }
}
