package io.github.mqmqgo.notificationlab;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.util.function.Consumer;

/** Client for the signature-protected, read-only HeadsUpCheck protocol in Flyme mod 精简版 mq.20+. */
final class GlassProbe {
    static final String MODULE = "io.github.mqmqgo.flymemod.lite";
    static final String PERMISSION = MODULE + ".permission.CHECK_HEADS_UP";
    static final String ACTION = MODULE + ".action.CHECK_HEADS_UP";
    static final String SYSTEM_UI = "com.android.systemui";
    static final int REPLY_TAG = 0x464d0000;
    private static final int MEASURED = 16, LAYER = 32, FILL = 64, BATCH = 128;
    private static final int WINDOW = 256, DECLINED = 512, WAITING = 1024;

    enum Tone { INFO, OK, WARNING }

    record Reading(Integer code, Tone tone, String title, String detail) {
        boolean pending() {
            return code != null && code > 0 && (code & WAITING) != 0;
        }
    }

    private final Context app;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Request pending;

    GlassProbe(Context app) { this.app = app; }

    String version() {
        try {
            String version = app.getPackageManager().getPackageInfo(MODULE, 0).versionName;
            return version == null ? "已安装" : version;
        } catch (PackageManager.NameNotFoundException | SecurityException missing) {
            return null;
        }
    }

    void read(Consumer<Reading> result) {
        cancel();
        if (version() == null) {
            result.accept(new Reading(null, Tone.INFO, "未找到 Flyme mod 精简版", "仍可发送测试通知。玻璃检测需要安装精简版 mq.20 或更新版本。"));
        } else if (app.getPackageManager().checkSignatures(app.getPackageName(), MODULE)
                != PackageManager.SIGNATURE_MATCH) {
            result.accept(new Reading(null, Tone.WARNING, "模块签名不同", "当前模块和工具签名不同，只能测试通知发送。"));
        } else if (app.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            result.accept(new Reading(null, Tone.WARNING, "未获得检测权限", "请确认已安装相同签名的精简版 mq.20 或更新版本，再重新安装工具。"));
        } else {
            pending = new Request(result);
            pending.start();
        }
    }

    void cancel() {
        if (pending != null) {
            pending.stop();
            pending = null;
        }
    }

    private final class Request extends BroadcastReceiver {
        private final Consumer<Reading> callback;
        private final Runnable retry = this::send;
        private final Runnable timeout = () -> finish(new Reading(null, Tone.WARNING,
                "未收到系统界面回复", "系统可能限制了直连检测。可在 Flyme mod 精简版 中点「检查悬浮通知」使用备用通道。"));

        Request(Consumer<Reading> callback) { this.callback = callback; }

        void start() {
            handler.postDelayed(retry, 1000);
            handler.postDelayed(timeout, 3200);
            send();
        }

        void send() {
            if (pending != this) return;
            Intent request = new Intent(ACTION).setPackage(SYSTEM_UI)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND);
            try {
                // The permission is required of the sender by the registered SystemUI receiver.
                app.sendOrderedBroadcast(request, null, this, handler, Integer.MIN_VALUE, null, null);
            } catch (RuntimeException blocked) {
                finish(new Reading(null, Tone.WARNING, "检测请求受限", "请在 Flyme mod 精简版 中使用「检查悬浮通知」。"));
            }
        }

        @Override public void onReceive(Context context, Intent intent) {
            int result = getResultCode();
            // Android can return zero when no receiver ran. Only tagged zero is a real result.
            if (pending == this && (result & 0xffff0000) == REPLY_TAG)
                finish(decode((short) result));
        }

        void stop() {
            handler.removeCallbacks(retry);
            handler.removeCallbacks(timeout);
        }

        void finish(Reading reading) {
            if (pending != this) return;
            cancel();
            callback.accept(reading);
        }
    }

    static Reading decode(int code) {
        if (code == -2) return new Reading(code, Tone.INFO, "正在加载设置", "系统界面已连接，请稍后重新检测。");
        if (code == -3) return new Reading(code, Tone.WARNING, "通知液态玻璃未启用", "请在 Flyme mod 精简版 中打开通知液态玻璃，等待设置同步。");
        if (code == -4) return new Reading(code, Tone.WARNING, "绘制接口未就绪", "系统界面已连接，悬浮通知绘制接口暂不可用。");
        if (code == 0) return new Reading(code, Tone.INFO, "已连接系统界面", "尚未识别到悬浮通知。可选「5 秒后发送」，然后回到桌面。");
        int path = code & 15;
        String route = switch (path) {
            case 1 -> "通知行";
            case 2 -> "卡片背景";
            case 3 -> "独立悬浮背景";
            case 4 -> "推送视图";
            case 5 -> "推送背景";
            case 6 -> "横屏悬浮窗";
            default -> null;
        };
        if (code < 0 || route == null || (code & ~2047) != 0)
            return new Reading(code, Tone.WARNING, "无法解析绘制状态", "可复制诊断结果，核对模块版本和状态码。");
        if ((code & MEASURED) == 0) return problem(code, route, "未取得可见区域");
        if ((code & LAYER) == 0) return problem(code, route, "玻璃图层未就绪");
        if ((code & WAITING) != 0) return new Reading(code, Tone.INFO, "窗口尚未确认", route + " · 仍保留系统背景");
        if ((code & DECLINED) != 0) return problem(code, route, "窗口未接收玻璃");
        if ((code & BATCH) == 0) return problem(code, route, "未收到玻璃合成区域");
        if ((code & FILL) == 0 && path != 6) return problem(code, route, "底色未绘制");
        return new Reading(code, Tone.OK, (code & WINDOW) != 0 ? "窗口已确认玻璃提交" : "已提交玻璃合成区域",
                route + " · 实际折射和模糊请以屏幕为准。");
    }

    private static Reading problem(int code, String route, String reason) {
        return new Reading(code, Tone.WARNING, reason, route + " · 可在悬浮卡片出现时重新检测。");
    }
}
