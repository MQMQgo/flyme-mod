package dev.rikumi.flymemod;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Last popup rendering stages only. Never retain rows, notification data or application identities. */
final class HeadsUpStatus {
    static final int ROW = 1, CARD = 2, DEDICATED = 3, PUSH_VIEW = 4, PUSH_DRAWABLE = 5, LANDSCAPE = 6;
    private static final int MEASURED = 16, LAYER = 32, FILL = 64, BATCH = 128;
    private static volatile HeadsUpStatus last;
    private volatile int path;
    private volatile boolean measured, layer, filled, batched;

    void measure(int route, boolean visible) {
        boolean first = path == 0;
        if (path != route && (visible || !measured)) path = route;
        if (visible && !measured) measured = true;
        if (first) last = this;
    }
    void layerReady() { layer = true; }
    void drewFill() { if (!filled) filled = true; }
    void inBatch() { if (!batched) batched = true; }
    static void clear() { last = null; }

    static int snapshot() {
        HeadsUpStatus s = last;
        return s == null ? 0 : s.path | (s.measured ? MEASURED : 0) | (s.layer ? LAYER : 0)
                | (s.filled ? FILL : 0) | (s.batched ? BATCH : 0);
    }

    static String describe(int code) {
        String route = switch (code & 15) {
            case ROW -> "通知行";
            case CARD -> "卡片背景";
            case DEDICATED -> "独立悬浮背景";
            case PUSH_VIEW -> "推送视图";
            case PUSH_DRAWABLE -> "推送背景";
            case LANDSCAPE -> "横屏悬浮窗";
            default -> null;
        };
        if (route == null) return "尚未识别到悬浮通知，请在桌面收到一条后再试";
        if ((code & MEASURED) == 0) return route + " · 未取得可见区域";
        if ((code & LAYER) == 0) return route + " · 玻璃图层未就绪";
        if ((code & BATCH) == 0) return route + " · 未收到玻璃合成区域";
        if ((code & FILL) == 0 && (code & 15) != LANDSCAPE) return route + " · 底色未绘制";
        return route + " · 已提交玻璃合成区域";
    }

    // A one-shot reply travels with the existing, UID-checked settings query.
    // No broadcasts, writes to preferences or provider calls from draw hooks.
    private static final String EXTRA = "dev.rikumi.flymemod.headsUpCheck";
    private static final AtomicReference<ResultReceiver> pending = new AtomicReference<>();

    static void request(Context context, Consumer<String> result) {
        Handler main = new Handler(Looper.getMainLooper());
        ResultReceiver receiver = new ResultReceiver(main) {
            @Override protected void onReceiveResult(int code, Bundle ignored) {
                if (pending.compareAndSet(this, null)) result.accept(describe(code));
            }
        };
        pending.set(receiver);
        main.postDelayed(() -> {
            if (pending.compareAndSet(receiver, null))
                result.accept("系统界面未响应，请确认已重启手机并启用模块");
        }, 4000);
        try { context.getContentResolver().notifyChange(ModuleSettings.URI, null); }
        catch (RuntimeException unavailable) {
            if (pending.compareAndSet(receiver, null)) result.accept("无法联系系统界面，请稍后重试");
        }
    }

    static boolean requested() { return pending.get() != null; }

    static void attach(MatrixCursor cursor, String callingPackage) {
        ResultReceiver receiver = pending.get();
        if (receiver == null || !"com.android.systemui".equals(callingPackage)) return;
        Bundle extras = new Bundle();
        extras.putParcelable(EXTRA, receiver);
        cursor.setExtras(extras);
    }

    static void reply(Cursor cursor) {
        try {
            ResultReceiver receiver = cursor.getExtras().getParcelable(EXTRA);
            if (receiver != null) receiver.send(snapshot(), null);
        } catch (RuntimeException ignored) {
            // A closed settings page must never interrupt a settings update.
        }
    }
}
