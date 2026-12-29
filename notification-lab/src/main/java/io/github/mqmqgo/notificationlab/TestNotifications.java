package io.github.mqmqgo.notificationlab;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import java.util.Locale;

final class TestNotifications {
    static final String BANNER = "banner";
    static final String STACK = "stack";

    enum Mode {
        SINGLE("悬浮", "发送一条高优先级通知，按系统设置响铃。可观察顶部卡片的模糊和折射。", 1, 0),
        LONG("长文", "展开长通知，检查底色和圆角是否跟随卡片变化。", 1, 0),
        BURST("连发", "每隔 1.5 秒发一条，共 3 条。系统可能限制连续横幅。", 3, 1500),
        PILE("堆叠", "发送 6 条静音通知，适合锁屏查看。系统可能自动分组。", 6, 350);

        final String label, hint;
        final int count, interval;

        Mode(String label, String hint, int count, int interval) {
            this.label = label;
            this.hint = hint;
            this.count = count;
            this.interval = interval;
        }

        String channel() { return this == PILE ? STACK : BANNER; }
    }

    private static final String[] SAMPLES = {
            "读书清单已更新", "周末出行提醒", "照片整理完成",
            "本周运动小结", "明日天气预报", "晚间阅读提醒"
    };

    private final Context context;
    private final NotificationManager manager;
    private int nextId = (int) SystemClock.elapsedRealtime();

    TestNotifications(Context context) {
        this.context = context;
        manager = context.getSystemService(NotificationManager.class);
        NotificationChannel banner = new NotificationChannel(BANNER,
                context.getString(R.string.channel_banner), NotificationManager.IMPORTANCE_HIGH);
        banner.setDescription("用于悬浮、长文和连续通知。请在系统设置中允许悬浮显示。");
        NotificationChannel stack = new NotificationChannel(STACK,
                context.getString(R.string.channel_stack), NotificationManager.IMPORTANCE_DEFAULT);
        stack.setDescription("用于观察锁屏和通知中心的多张卡片。");
        stack.setSound(null, null);
        stack.enableVibration(false);
        // Keep user settings intact. A disabled channel is never replaced with a new ID.
        manager.createNotificationChannel(banner);
        manager.createNotificationChannel(stack);
    }

    boolean permission() {
        return Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    boolean enabled() { return permission() && manager.areNotificationsEnabled(); }

    int importance(Mode mode) {
        NotificationChannel channel = manager.getNotificationChannel(mode.channel());
        return channel == null ? NotificationManager.IMPORTANCE_NONE : channel.getImportance();
    }

    String channelState(Mode mode) {
        int level = importance(mode);
        if (level == NotificationManager.IMPORTANCE_NONE) return "已关闭";
        if (level >= NotificationManager.IMPORTANCE_HIGH) return "高优先级";
        if (level == NotificationManager.IMPORTANCE_DEFAULT) return "普通优先级";
        return "低优先级";
    }

    String dnd() {
        return switch (manager.getCurrentInterruptionFilter()) {
            case NotificationManager.INTERRUPTION_FILTER_ALL -> "已关闭";
            case NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "仅优先通知";
            case NotificationManager.INTERRUPTION_FILTER_ALARMS -> "仅闹钟";
            case NotificationManager.INTERRUPTION_FILTER_NONE -> "已开启";
            default -> "状态未知";
        };
    }

    // getActiveNotifications() returns only this package's own notifications.
    int activeCount() { return activeCount(null); }

    int activeCount(int[] ids) {
        try {
            int count = 0;
            for (StatusBarNotification sbn : manager.getActiveNotifications()) {
                if ((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                if (ids == null) count++;
                else for (int id : ids) {
                    if (id == sbn.getId()) { count++; break; }
                }
            }
            return count;
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    void clear() { manager.cancelAll(); }

    int send(Mode mode, int index) {
        int id = ++nextId;
        Intent launch = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder card = new Notification.Builder(context, mode.channel())
                .setContentIntent(open)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(0xff2566e9)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis());
        switch (mode) {
            case SINGLE -> card.setContentTitle("悬浮通知测试")
                    .setContentText("观察卡片中央的模糊和边缘折射，点此返回查看检测结果。");
            case LONG -> {
                String body = "下拉展开通知，观察卡片是否完整覆盖文字区域。\n"
                        + "缓慢滑动卡片，查看边缘折射是否随圆角移动。\n"
                        + "收起后再展开，检查中央模糊、底色和操作按钮。";
                card.setContentTitle("长文展开测试").setContentText("展开这条通知，测试卡片高度变化。")
                        .setStyle(new Notification.BigTextStyle().bigText(body))
                        .addAction(new Notification.Action.Builder(null, "查看检测", open).build());
            }
            case BURST -> card.setContentTitle("连续通知测试  " + (index + 1) + " / " + mode.count)
                    .setContentText("观察新旧横幅切换时，玻璃背景是否跟随当前卡片。");
            case PILE -> card.setContentTitle(String.format(Locale.ROOT, "%02d  %s", index + 1, SAMPLES[index]))
                    .setContentText("堆叠测试  " + (index + 1) + " / " + mode.count + "  ·  上滑查看其余卡片")
                    .setGroup("sample." + id);
        }
        manager.notify(id, card.build());
        return id;
    }
}
