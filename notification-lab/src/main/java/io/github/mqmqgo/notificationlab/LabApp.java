package io.github.mqmqgo.notificationlab;

import android.app.Application;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static io.github.mqmqgo.notificationlab.TestNotifications.Mode;

/** In-memory state survives activity rotation and returning from the home screen. */
public final class LabApp extends Application {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    static final class Run {
        final Mode mode;
        final long start;
        final int[] ids;
        int sent;
        int remaining;

        Run(Mode mode, boolean delayed) {
            this.mode = mode;
            ids = new int[mode.count];
            remaining = delayed ? 5 : 0;
            start = SystemClock.elapsedRealtime() + remaining * 1000L;
        }
    }

    TestNotifications notifications;
    GlassProbe probe;
    GlassProbe.Reading reading;
    Mode mode = Mode.SINGLE;
    Run active;
    Runnable observer;
    String result = "尚未发送";
    String checkedAt = "";
    private long lastCheck;
    boolean checking;
    boolean unchanged;

    @Override public void onCreate() {
        super.onCreate();
        notifications = new TestNotifications(this);
        probe = new GlassProbe(this);
    }

    void changed() {
        if (observer != null) observer.run();
    }

    void refreshIfStale() {
        if (active == null && !checking && (reading == null || SystemClock.elapsedRealtime() - lastCheck > 5000))
            check(null);
    }

    void start(boolean delayed) {
        if (active != null) return;
        probe.cancel();
        checking = false;
        active = new Run(mode, delayed);
        result = delayed ? "可切回桌面或锁屏" : "正在准备通知";
        try {
            // Always started by a visible activity. Never restart a test after process death.
            if (startService(new Intent(this, SendService.class)) == null)
                finish("无法启动发送，请在前台重试");
        } catch (RuntimeException blocked) {
            finish("系统限制了发送，请在前台重试");
        }
        changed();
    }

    void finish(String message) {
        active = null;
        result = message;
        changed();
    }

    void stop(boolean clear) {
        if (active != null) {
            int sent = active.sent;
            active = null;
            probe.cancel();
            checking = false;
            stopService(new Intent(this, SendService.class));
            result = sent == 0 ? "已取消发送" : "已停止，已提交 " + sent + " 条";
        }
        if (clear) {
            try {
                notifications.clear();
                result = "已清空测试通知";
            } catch (RuntimeException blocked) {
                result = "清空失败，请在通知栏移除";
            }
        }
        changed();
    }

    void check(Runnable complete) {
        checking = true;
        changed();
        probe.read(next -> {
            unchanged = reading != null && next.code() != null && next.code() > 0
                    && next.code().equals(reading.code());
            reading = next;
            checkedAt = time();
            lastCheck = SystemClock.elapsedRealtime();
            checking = false;
            changed();
            if (complete != null) complete.run();
        });
    }

    String guidance() {
        if (!notifications.enabled()) return "请先允许通知。首次发送时可直接授权。";
        int level = notifications.importance(mode);
        if (level == NotificationManager.IMPORTANCE_NONE) return "此渠道已关闭，点下方渠道设置开启。";
        if (mode != Mode.PILE && level < NotificationManager.IMPORTANCE_HIGH)
            return "渠道优先级偏低，可能只进通知栏。请检查悬浮显示设置。";
        return mode.hint;
    }

    String count() {
        int total = notifications.activeCount();
        return total < 0 ? "通知栏数量未知" : "通知栏 " + total + " 条";
    }

    static String time() { return LocalTime.now().format(CLOCK); }

    String diagnostics() {
        String version = probe.version();
        StringBuilder report = new StringBuilder("通知调试 1.0.0 · ").append(time())
                .append("\n").append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")")
                .append("\nFlyme mod 精简版 ").append(version == null ? "未找到" : version)
                .append("\n通知").append(notifications.enabled() ? "允许" : "受限")
                .append(" · 悬浮渠道 ").append(notifications.channelState(Mode.SINGLE))
                .append(" · 堆叠渠道 ").append(notifications.channelState(Mode.PILE))
                .append(" · 勿扰 ").append(notifications.dnd())
                .append("\n").append(result).append(" · ").append(count());
        if (reading != null) {
            report.append("\n最近检测 ").append(checkedAt).append(" · ").append(reading.title())
                    .append("\n").append(reading.detail());
            if (reading.code() != null)
                report.append(String.format(Locale.ROOT, " [0x%04X]", reading.code() & 0xffff));
            if (unchanged) report.append(" · 与上次检测相同");
            report.append("\n系统仅返回最近一次状态，无法关联具体通知。");
        }
        if (checking) report.append("\n检测中");
        return report.toString();
    }
}
