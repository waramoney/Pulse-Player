package com.thebestinsight.stockradar;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.util.regex.Pattern;

/** Android 시스템 알림(포착 알림 채널). */
final class Notifier {
    static final String CHANNEL_ID = "research_alerts";
    private static final Pattern SAFE_PATH = Pattern.compile("^[A-Za-z0-9._\\-]+\\.html(?:[?#][A-Za-z0-9._\\-=&#%]*)?$");

    private Notifier() {
    }

    static void createChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription(ctx.getString(R.string.channel_alerts_desc));
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    static boolean enabled(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled();
    }

    /** 앱 도메인 안의 상대경로(member.html#radar 등)만 허용합니다. */
    static String safePath(String path) {
        if (path == null) return null;
        String p = path.trim();
        while (p.startsWith("/")) p = p.substring(1);
        return SAFE_PATH.matcher(p).matches() ? p : null;
    }

    static void show(Context ctx, String title, String body, String path) {
        if (!enabled(ctx)) return;
        createChannel(ctx);
        Intent open = new Intent(ctx, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String safe = safePath(path);
        open.putExtra(MainActivity.EXTRA_PATH, safe != null ? safe : "member.html");
        int id = (title + "|" + body).hashCode();
        PendingIntent pi = PendingIntent.getActivity(ctx, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_radar)
                .setColor(ContextCompat.getColor(ctx, R.color.brand_accent))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pi)
                .setAutoCancel(true);
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build());
        } catch (SecurityException ignored) {
        }
    }
}
