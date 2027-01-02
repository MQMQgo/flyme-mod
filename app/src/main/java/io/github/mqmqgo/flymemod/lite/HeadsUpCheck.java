package io.github.mqmqgo.flymemod.lite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.function.Consumer;
import java.util.function.IntSupplier;

/** One on-demand, read-only check. No IPC or settings work from drawing callbacks. */
final class HeadsUpCheck extends BroadcastReceiver {
    static final String SYSTEM_UI = "com.android.systemui";
    static final String ACTION = BuildConfig.APPLICATION_ID + ".action.CHECK_HEADS_UP";
    static final String PERMISSION = BuildConfig.APPLICATION_ID + ".permission.CHECK_HEADS_UP";
    static final String COLUMN = "_heads_up_request";
    private static final String STATUS = "status";
    private static final int NO_REPLY = Integer.MIN_VALUE;
    // An undelivered ordered broadcast may return a default result (zero).
    // Mark real replies so a genuine "connected, no popup yet" is unambiguous.
    private static final int REPLY_TAG = 0x464d0000;

    // SystemUI side. Only the module's signing identity may request a snapshot.
    static void register(Context context, IntSupplier status) {
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (isOrderedBroadcast() && ACTION.equals(intent.getAction()))
                    setResultCode(REPLY_TAG | (status.getAsInt() & 0xffff));
            }
        }, new IntentFilter(ACTION), PERMISSION, new Handler(Looper.getMainLooper()),
                Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_EXPORTED : 0);
    }

    // Only for ROMs that filter the direct broadcast. Called on the settings worker.
    static void replyIfRequested(Context context, Cursor cursor, IntSupplier status) {
        try {
            int index = cursor.getColumnIndex(COLUMN);
            if (index < 0) return;
            Bundle reply = new Bundle();
            reply.putInt(STATUS, status.getAsInt());
            context.getContentResolver().call(ModuleSettings.URI, ACTION,
                    Integer.toString(cursor.getInt(index)), reply);
        } catch (RuntimeException ignored) {
            // A failed diagnostic must not prevent SystemUI from applying settings.
        }
    }

    // Module side. Only the main thread starts or completes a check. Provider
    // threads may read the current request and post a matching reply back to it.
    private static volatile HeadsUpCheck pending;
    private static int sequence = (int) SystemClock.elapsedRealtimeNanos();
    private final int id = ++sequence;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context app;
    private Consumer<String> result;
    private volatile boolean fallback, settingsRead;
    private final Runnable retry = this::retryViaSettings;
    private final Runnable timeout = () -> finish(settingsRead
            ? "系统界面已读取设置，但未返回绘制状态，点此重试"
            : "本次未收到检测结果，点此重试");

    private HeadsUpCheck(Context context, Consumer<String> result) {
        app = context.getApplicationContext();
        this.result = result;
    }

    static Runnable request(Context context, Consumer<String> result) {
        HeadsUpCheck check = new HeadsUpCheck(context, result);
        if (pending != null) pending.finish("检测已取消，点此重试");
        pending = check;
        check.main.postDelayed(check.retry, 1000);
        // Android may defer a background content observer by 10 seconds.
        check.main.postDelayed(check.timeout, 13000);
        try {
            Intent intent = new Intent(ACTION).setPackage(SYSTEM_UI)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND);
            check.app.sendOrderedBroadcast(intent, null, check, check.main, NO_REPLY, null, null);
        } catch (RuntimeException blocked) {
            check.retryViaSettings();
        }
        return () -> check.finish(null);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (pending != this) return;
        int code = getResultCode();
        if ((code & 0xffff0000) != REPLY_TAG) retryViaSettings();
        else finish(HeadsUpStatus.describe((short) code));
    }

    private void retryViaSettings() {
        if (pending != this || fallback) return;
        fallback = true;
        try {
            app.getContentResolver().notifyChange(ModuleSettings.URI, null, 0);
        } catch (RuntimeException blocked) {
            finish("无法发送检测请求，点此重试");
        }
    }

    static Integer fallbackId() {
        HeadsUpCheck check = pending;
        if (check == null || !check.fallback) return null;
        check.settingsRead = true;
        return check.id;
    }

    static void receive(String id, Bundle reply) {
        HeadsUpCheck check = pending;
        if (check == null || !check.fallback || !Integer.toString(check.id).equals(id) || reply == null) return;
        int code = reply.getInt(STATUS, NO_REPLY);
        if (code != NO_REPLY) check.main.post(() -> check.finish(HeadsUpStatus.describe(code)));
    }

    private void finish(String message) {
        if (pending != this) return;
        pending = null;
        main.removeCallbacks(retry);
        main.removeCallbacks(timeout);
        Consumer<String> callback = result;
        result = null;
        if (message != null) callback.accept(message);
    }
}
