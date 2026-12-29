package io.github.mqmqgo.notificationlab;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

/** One bounded foreground-initiated test. No alarms, persistent service or repeating jobs. */
public final class SendService extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LabApp app;
    private LabApp.Run run;
    private int startId;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        startId = id;
        app = (LabApp) getApplication();
        if (app.active == null) {
            stopSelf(id);
        } else if (app.active != run) {
            handler.removeCallbacksAndMessages(null);
            run = app.active;
            tick();
        }
        return START_NOT_STICKY;
    }

    private void tick() {
        if (app.active != run) return;
        long now = SystemClock.elapsedRealtime();
        long left = run.start - now;
        if (left > 0) {
            run.remaining = (int) ((left + 999) / 1000);
            app.changed();
            handler.postDelayed(this::tick, Math.min(1000, left));
            return;
        }
        run.remaining = 0;
        if (now - run.start > 10_000) {
            end("发送超时，已停止测试");
            return;
        }
        TestNotifications sender = app.notifications;
        try {
            if (!sender.enabled() || sender.importance(run.mode) == NotificationManager.IMPORTANCE_NONE) {
                end("通知或渠道已关闭");
                return;
            }
            run.ids[run.sent] = sender.send(run.mode, run.sent);
        } catch (RuntimeException rejected) {
            end("发送失败，请检查通知设置");
            return;
        }
        run.sent++;
        app.result = run.mode.label + " · 已提交 " + run.sent + " 条";
        app.changed();
        if (run.sent < run.mode.count) handler.postDelayed(this::tick, run.mode.interval);
        else handler.postDelayed(() -> inspect(true), 1400);
    }

    private void inspect(boolean retry) {
        if (app.active != run) return;
        if (retry) {
            // This is a point-in-time count, not proof a banner appeared. Tapping
            // a card before this check may already have dismissed it.
            int stillActive = app.notifications.activeCount(run.ids);
            if (stillActive >= 0) app.result += " · 复查时仍在栏 " + stillActive + " 条";
        }
        app.check(() -> {
            if (app.active != run) return;
            if (retry && app.reading.pending()) handler.postDelayed(() -> inspect(false), 800);
            else end(app.result);
        });
    }

    private void end(String message) {
        if (app.active == run) app.finish(message);
        stopSelf(startId);
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (run != null && app.active == run) {
            app.probe.cancel();
            app.checking = false;
            app.finish("测试已停止");
        }
        super.onDestroy();
    }
}
