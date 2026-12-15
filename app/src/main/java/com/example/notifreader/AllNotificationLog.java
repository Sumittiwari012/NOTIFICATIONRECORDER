package com.example.notifreader;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared in-memory list of EVERY notification the listener sees (any app), with
 * all the data that could be extracted from it. Shown in the "All notifications"
 * section of MainActivity.
 *
 * Kept in memory only: nothing here is written to disk or uploaded, and it is
 * cleared on log out. The newest entry is first.
 */
public class AllNotificationLog {

    public static class Entry {
        public final long seq;          // unique number, used to remember which cards are expanded
        public final String key;        // Android's key for the notification
        public final String pkg;        // package name of the app
        public final String app;        // app name
        public final String time;       // when it was posted
        public final String title;
        public final String text;       // the fullest text found
        public final String details;    // every field, as readable lines
        public final String signature;  // used to skip identical re-posts
        public volatile String removed = "";   // filled in when the notification disappears

        public Entry(String key, String pkg, String app, String time, String title,
                     String text, String details, String signature) {
            this.seq = nextSeq();
            this.key = key;
            this.pkg = pkg;
            this.app = app;
            this.time = time;
            this.title = title;
            this.text = text;
            this.details = details;
            this.signature = signature;
        }
    }

    private static final int MAX = 300;
    private static final List<Entry> items = new ArrayList<>();
    private static long counter = 0;

    public static volatile Runnable onChange;

    private static synchronized long nextSeq() {
        return ++counter;
    }

    /** A copy of the list that is safe to loop over while new ones arrive. */
    public static synchronized List<Entry> snapshot() {
        return new ArrayList<>(items);
    }

    public static synchronized int size() {
        return items.size();
    }

    public static void add(Entry e) {
        synchronized (AllNotificationLog.class) {
            // An app that re-posts the very same content (progress bars, media players)
            // would fill the list, so skip it while the earlier copy is still showing.
            for (Entry old : items) {
                if (old.key.equals(e.key)) {
                    if (old.removed.isEmpty() && old.signature.equals(e.signature)) return;
                    break;
                }
            }
            items.add(0, e);
            while (items.size() > MAX) items.remove(items.size() - 1);
        }
        fire();
    }

    /** Called when a notification disappears (dismissed, tapped, cancelled by the app...). */
    public static void markRemoved(String key, String reason) {
        boolean changed = false;
        synchronized (AllNotificationLog.class) {
            for (Entry e : items) {
                if (e.key.equals(key) && e.removed.isEmpty()) {
                    e.removed = reason;
                    changed = true;
                    break;
                }
            }
        }
        if (changed) fire();
    }

    public static void clear() {
        synchronized (AllNotificationLog.class) {
            items.clear();
        }
        fire();
    }

    private static void fire() {
        Runnable r = onChange;
        if (r != null) r.run();
    }
}
