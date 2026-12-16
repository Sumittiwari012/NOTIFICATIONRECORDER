package com.example.notifreader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Listens to notifications and keeps an in-memory copy of EVERY one for the
 * "All notifications" tab (see AllNotificationLog). Memory only, never uploaded.
 *
 * Payments are no longer read from notifications here: they are read from the Paytm
 * Transactions list in the Website tab, and uploaded from there (PaytmNotesScript ->
 * MainActivity "GscBridge.upload" -> ApiClient.sendTransaction).
 */
public class NotificationReaderService extends NotificationListenerService {

    private static final String CHANNEL_ID = "reader_status";

    // Called when Android connects us to the notification stream
    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        startInForeground();
    }

    // If Android/MIUI disconnects us, ask to be reconnected
    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        requestRebind(new ComponentName(this, NotificationReaderService.class));
    }

    private void startInForeground() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "Reader status", NotificationManager.IMPORTANCE_LOW));

            Notification n = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("Notification reader is running")
                    .setContentText("Watching notifications")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setOngoing(true)
                    .build();

            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            // If this fails the listener still works, just less protected
        }
    }

    // A notification went away: note how, in the "All notifications" tab
    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        try {
            AllNotificationLog.markRemoved(sbn.getKey(), removalReason(reason));
        } catch (Exception ignored) { }
        super.onNotificationRemoved(sbn, rankingMap, reason);
    }

    private static String removalReason(int reason) {
        switch (reason) {
            case 1: return "tapped";
            case 2: return "dismissed by you";
            case 3: return "'clear all' pressed";
            case 4: return "error";
            case 5: return "app updated";
            case 6: return "app force-stopped";
            case 8: return "cancelled by the app";
            case 9: return "cancelled by the app (all)";
            case 10: return "cancelled by a listener";
            case 11: return "cancelled by a listener (all)";
            case 12: return "group summary removed";
            case 13: return "grouping changed";
            case 18: return "snoozed";
            case 19: return "timed out";
            default: return "code " + reason;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            AllNotificationLog.add(NotificationExtractor.extract(this, sbn));
        } catch (Exception ignored) {
            // a strange notification must never stop the reader
        }
    }
}
