package com.example.notifreader;

import android.app.Notification;
import android.app.RemoteInput;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.lang.reflect.Array;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Pulls out everything Android lets a notification listener read from one
 * notification: the visible text, the app, the channel, flags, actions, ranking
 * and finally the complete raw "extras" bundle (which holds anything an app put
 * in, such as chat messages, progress, pictures and custom keys).
 */
final class NotificationExtractor {

    private static final int MAX_VALUE = 3000;   // longest single value kept

    private NotificationExtractor() { }

    @SuppressWarnings("deprecation")
    static AllNotificationLog.Entry extract(NotificationListenerService svc, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        String pkg = sbn.getPackageName();
        String app = appName(svc, pkg);

        // ── the visible text ──
        String title = text(ex, Notification.EXTRA_TITLE);
        String bigTitle = text(ex, Notification.EXTRA_TITLE_BIG);
        String body = text(ex, Notification.EXTRA_TEXT);
        String bigText = text(ex, Notification.EXTRA_BIG_TEXT);
        String sub = text(ex, Notification.EXTRA_SUB_TEXT);
        String info = text(ex, Notification.EXTRA_INFO_TEXT);
        String summary = text(ex, Notification.EXTRA_SUMMARY_TEXT);
        String convTitle = text(ex, Notification.EXTRA_CONVERSATION_TITLE);
        String ticker = n.tickerText == null ? "" : n.tickerText.toString().trim();

        StringBuilder lines = new StringBuilder();
        try {
            CharSequence[] arr = ex == null ? null : ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (arr != null) {
                for (CharSequence c : arr) {
                    if (c != null) lines.append(lines.length() > 0 ? "\n" : "").append(c.toString().trim());
                }
            }
        } catch (Exception ignored) { }

        String shownTitle = !title.isEmpty() ? title : (!bigTitle.isEmpty() ? bigTitle : convTitle);
        String shownText = bigText.length() > body.length() ? bigText : body;
        if (shownText.isEmpty() && lines.length() > 0) shownText = lines.toString();
        if (shownText.isEmpty()) shownText = ticker;

        String time = new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault())
                .format(new Date(sbn.getPostTime()));

        StringBuilder d = new StringBuilder();

        // ── source ──
        section(d, "Source");
        kv(d, "App", app);
        kv(d, "Package", pkg);
        kv(d, "Notification id", sbn.getId());
        kv(d, "Tag", sbn.getTag());
        kv(d, "Key", sbn.getKey());
        kv(d, "Group key", sbn.getGroupKey());
        kv(d, "Override group key", sbn.getOverrideGroupKey());
        kv(d, "User", sbn.getUser());
        kv(d, "Posted at", time + "  (" + sbn.getPostTime() + ")");
        if (n.when > 0) {
            kv(d, "Notification time (when)", new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault())
                    .format(new Date(n.when)));
        }

        // ── content ──
        section(d, "Content");
        kv(d, "Title", title);
        kv(d, "Big title", bigTitle);
        kv(d, "Text", body);
        kv(d, "Big text", bigText);
        kv(d, "Sub text", sub);
        kv(d, "Info text", info);
        kv(d, "Summary text", summary);
        kv(d, "Conversation title", convTitle);
        kv(d, "Ticker text", ticker);
        kv(d, "Text lines", lines.length() > 0 ? "\n" + lines : "");

        // ── behaviour ──
        section(d, "Behaviour");
        kv(d, "Category", n.category);
        kv(d, "Channel id", n.getChannelId());
        kv(d, "Flags", flagNames(n.flags) + "  (" + n.flags + ")");
        kv(d, "Ongoing", sbn.isOngoing());
        kv(d, "Clearable", sbn.isClearable());
        kv(d, "Priority", n.priority);
        kv(d, "Visibility", visibilityName(n.visibility));
        kv(d, "Number", n.number > 0 ? n.number : null);
        kv(d, "Colour", n.color != 0 ? String.format("#%08X", n.color) : null);
        kv(d, "Sort key", n.getSortKey());
        kv(d, "Group", n.getGroup());
        kv(d, "Group alert behaviour", n.getGroupAlertBehavior());
        kv(d, "Timeout after (ms)", n.getTimeoutAfter() > 0 ? n.getTimeoutAfter() : null);
        kv(d, "Badge icon type", n.getBadgeIconType());
        kv(d, "Shortcut id", n.getShortcutId());
        kv(d, "Settings text", n.getSettingsText());
        kv(d, "Defaults", n.defaults != 0 ? n.defaults : null);
        kv(d, "Sound", n.sound);
        kv(d, "Vibrate pattern", n.vibrate == null ? null : Arrays.toString(n.vibrate));
        kv(d, "LED colour", n.ledARGB != 0 ? String.format("#%08X", n.ledARGB) : null);

        // ── buttons and intents ──
        section(d, "Actions and intents");
        Notification.Action[] acts = n.actions;
        if (acts != null) {
            for (int i = 0; i < acts.length; i++) {
                Notification.Action a = acts[i];
                if (a == null) continue;
                StringBuilder s = new StringBuilder();
                s.append('"').append(a.title).append('"');
                RemoteInput[] ri = a.getRemoteInputs();
                if (ri != null && ri.length > 0) {
                    s.append("  (reply field: ");
                    for (int j = 0; j < ri.length; j++) {
                        if (j > 0) s.append(", ");
                        s.append(ri[j].getLabel()).append(" / key=").append(ri[j].getResultKey());
                    }
                    s.append(')');
                }
                kv(d, "Button " + (i + 1), s);
            }
        }
        kv(d, "Opens when tapped", n.contentIntent != null ? "yes" : null);
        kv(d, "Runs when dismissed", n.deleteIntent != null ? "yes" : null);
        kv(d, "Full-screen intent", n.fullScreenIntent != null ? "yes" : null);
        kv(d, "Has a public (lock screen) version", n.publicVersion != null ? "yes" : null);

        // ── icons ──
        section(d, "Icons");
        kv(d, "Small icon", n.getSmallIcon());
        kv(d, "Large icon", n.getLargeIcon());

        // ── what the system thinks of it ──
        section(d, "System ranking");
        try {
            NotificationListenerService.RankingMap rm = svc.getCurrentRanking();
            NotificationListenerService.Ranking r = new NotificationListenerService.Ranking();
            if (rm != null && rm.getRanking(sbn.getKey(), r)) {
                kv(d, "Importance", importanceName(r.getImportance()));
                kv(d, "Rank (position)", r.getRank());
                if (r.getChannel() != null) {
                    kv(d, "Channel name", r.getChannel().getName());
                    kv(d, "Channel description", r.getChannel().getDescription());
                }
                kv(d, "Ambient", r.isAmbient());
                kv(d, "Can show badge", r.canShowBadge());
                kv(d, "Matches do-not-disturb filter", r.matchesInterruptionFilter());
                if (Build.VERSION.SDK_INT >= 28) kv(d, "App suspended", r.isSuspended());
            }
        } catch (Exception ignored) { }

        // ── everything else the app put in ──
        section(d, "All extras (raw)");
        dumpBundle(d, ex, "", 0);

        // Same content = same signature, so identical re-posts can be skipped
        String signature = shownTitle + "\u0001" + body + "\u0001" + bigText + "\u0001" + sub + "\u0001"
                + info + "\u0001" + summary + "\u0001" + lines + "\u0001"
                + (ex == null ? "" : ex.getInt(Notification.EXTRA_PROGRESS, -1));

        return new AllNotificationLog.Entry(sbn.getKey(), pkg, app, time, shownTitle,
                shownText, d.toString().trim(), signature);
    }

    // ── helpers ──────────────────────────────────────────────────────

    private static String appName(NotificationListenerService svc, String pkg) {
        try {
            PackageManager pm = svc.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().trim();
        } catch (Exception e) {
            return pkg;
        }
    }

    private static String text(Bundle ex, String key) {
        if (ex == null) return "";
        try {
            CharSequence cs = ex.getCharSequence(key);
            return cs == null ? "" : cs.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void section(StringBuilder sb, String name) {
        sb.append('\n').append("── ").append(name).append(" ──").append('\n');
    }

    private static void kv(StringBuilder sb, String k, Object v) {
        if (v == null) return;
        String s = String.valueOf(v);
        if (s.isEmpty() || s.equals("null")) return;
        sb.append(k).append(": ").append(cut(s)).append('\n');
    }

    private static String cut(String s) {
        return s.length() > MAX_VALUE ? s.substring(0, MAX_VALUE) + "… (cut)" : s;
    }

    @SuppressWarnings("deprecation")
    private static void dumpBundle(StringBuilder sb, Bundle b, String indent, int depth) {
        if (b == null) return;
        TreeSet<String> keys;
        try {
            keys = new TreeSet<>(b.keySet());
        } catch (Exception e) {
            sb.append(indent).append("(could not read)\n");
            return;
        }
        for (String k : keys) {
            Object v;
            try {
                v = b.get(k);
            } catch (Exception e) {
                v = "(could not read)";
            }
            sb.append(indent).append(k).append(" = ");
            appendValue(sb, v, indent, depth);
            sb.append('\n');
        }
    }

    private static void appendValue(StringBuilder sb, Object v, String indent, int depth) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Bundle) {
            if (depth >= 4) { sb.append("{…}"); return; }
            sb.append('\n');
            dumpBundle(sb, (Bundle) v, indent + "    ", depth + 1);
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') sb.setLength(sb.length() - 1);
        } else if (v instanceof Bitmap) {
            Bitmap bm = (Bitmap) v;
            sb.append("Bitmap ").append(bm.getWidth()).append('x').append(bm.getHeight());
        } else if (v instanceof CharSequence) {
            sb.append('"').append(cut(v.toString())).append('"');
        } else if (v instanceof List) {
            appendItems(sb, ((List<?>) v).toArray(), indent, depth);
        } else if (v.getClass().isArray()) {
            int len = Array.getLength(v);
            Object[] items = new Object[len];
            for (int i = 0; i < len; i++) items[i] = Array.get(v, i);
            appendItems(sb, items, indent, depth);
        } else {
            sb.append(cut(String.valueOf(v)));
        }
    }

    private static void appendItems(StringBuilder sb, Object[] items, String indent, int depth) {
        sb.append('[').append(items.length).append(" items]");
        int shown = Math.min(items.length, 30);
        for (int i = 0; i < shown; i++) {
            sb.append('\n').append(indent).append("  #").append(i + 1).append(": ");
            appendValue(sb, items[i], indent + "    ", depth + 1);
        }
        if (items.length > shown) sb.append('\n').append(indent).append("  … ").append(items.length - shown).append(" more");
    }

    private static String flagNames(int f) {
        StringBuilder s = new StringBuilder();
        flag(s, f, Notification.FLAG_ONGOING_EVENT, "ongoing");
        flag(s, f, Notification.FLAG_NO_CLEAR, "no-clear");
        flag(s, f, Notification.FLAG_AUTO_CANCEL, "auto-cancel");
        flag(s, f, Notification.FLAG_FOREGROUND_SERVICE, "foreground-service");
        flag(s, f, Notification.FLAG_GROUP_SUMMARY, "group-summary");
        flag(s, f, Notification.FLAG_LOCAL_ONLY, "local-only");
        flag(s, f, Notification.FLAG_ONLY_ALERT_ONCE, "alert-once");
        flag(s, f, Notification.FLAG_INSISTENT, "insistent");
        flag(s, f, Notification.FLAG_SHOW_LIGHTS, "lights");
        flag(s, f, Notification.FLAG_HIGH_PRIORITY, "high-priority");
        return s.length() == 0 ? "none" : s.toString();
    }

    private static void flag(StringBuilder s, int flags, int bit, String name) {
        if ((flags & bit) != 0) s.append(s.length() > 0 ? ", " : "").append(name);
    }

    private static String visibilityName(int v) {
        switch (v) {
            case Notification.VISIBILITY_SECRET: return "secret (hidden on lock screen)";
            case Notification.VISIBILITY_PRIVATE: return "private (content hidden on lock screen)";
            case Notification.VISIBILITY_PUBLIC: return "public";
            default: return String.valueOf(v);
        }
    }

    private static String importanceName(int i) {
        switch (i) {
            case 0: return "none (blocked)";
            case 1: return "min";
            case 2: return "low";
            case 3: return "default";
            case 4: return "high";
            case 5: return "max";
            default: return String.valueOf(i);
        }
    }
}
