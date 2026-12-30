package com.defha.montaji;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Foreground service that keeps long exports and AI runs alive
 * when the user leaves the app or locks the phone. The work
 * itself runs on the activity's threads; this only holds the
 * process priority and shows progress.
 */
public final class WorkService extends Service {
    private static final String CHANNEL = "montaji-work";
    private static final int NOTIF_ID = 41;

    public static void start(Context context, String title) {
        Intent intent = new Intent(context, WorkService.class);
        intent.putExtra("title", title);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {
        }
    }

    public static void update(Context context, String title,
            int percent) {
        Intent intent = new Intent(context, WorkService.class);
        intent.putExtra("title", title);
        intent.putExtra("percent", percent);
        try {
            context.startService(intent);
        } catch (Exception ignored) {
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context,
                    WorkService.class));
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String title = intent != null
                ? intent.getStringExtra("title") : null;
        int percent = intent != null
                ? intent.getIntExtra("percent", -1) : -1;
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "مونتاجي — العمل الجاري",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0,
                open, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        builder.setContentTitle(title != null ? title : "مونتاجي")
                .setContentText(percent >= 0
                        ? percent + "٪" : "جارٍ العمل…")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentIntent(pending)
                .setOngoing(true);
        if (percent >= 0) {
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        try {
            startForeground(NOTIF_ID, builder.build());
        } catch (Exception ignored) {
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
