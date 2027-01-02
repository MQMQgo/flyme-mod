package io.github.mqmqgo.flymemod.lite;

/** Last popup rendering stages only. Never retain rows, notification data or application identities. */
final class HeadsUpStatus {
    static final int ROW = 1, CARD = 2, DEDICATED = 3, PUSH_VIEW = 4, PUSH_DRAWABLE = 5, LANDSCAPE = 6;
    private static final int MEASURED = 16, LAYER = 32, FILL = 64, BATCH = 128;
    private static final int WINDOW = 256, DECLINED = 512, WAITING = 1024;
    private static volatile HeadsUpStatus last;
    private volatile int path;
    private volatile boolean measured, layer, filled;
    private volatile int submission;
    private volatile boolean accepted;
    private boolean waiting;
    private long ticket;

    void measure(int route, boolean visible) {
        boolean first = path == 0;
        if (path != route && (visible || !measured)) path = route;
        if (visible && !measured) measured = true;
        if (first) last = this;
    }
    void layerReady() { layer = true; }
    void drewFill() { if (!filled) filled = true; }
    // Transitions are serialized by the window compositor. The UI only needs
    // a volatile read on an unchanged frame. Never retain a view in this record.
    boolean accepted() { return accepted; }
    boolean needsDispatch() { return submission == DECLINED; }
    long beginSubmission() {
        layerReady();
        if (waiting || accepted) return 0;
        waiting = true;
        submission = WAITING;
        return ++ticket;
    }
    boolean committed(long id) {
        if (!waiting || id != ticket) return false;
        waiting = false;
        submission = BATCH | WINDOW;
        accepted = true;
        return true;
    }
    void inBatch() {
        waiting = false;
        submission = BATCH;
        accepted = true;
    }
    void declined() {
        withdrawn();
        submission = DECLINED;
    }
    void withdrawn() {
        waiting = false;
        accepted = false;
    }
    static void clear() { last = null; }

    static int snapshot() {
        HeadsUpStatus s = last;
        return s == null ? 0 : s.path | (s.measured ? MEASURED : 0) | (s.layer ? LAYER : 0)
                | (s.filled ? FILL : 0) | s.submission;
    }

    // Zero is a valid reply, even before the first popup. Negative values describe
    // the SystemUI instance that answered, not a failure to reach that instance.
    private static final int LOADING = -2, DISABLED = -3, UNAVAILABLE = -4;

    static int report(boolean loaded, boolean glass, boolean hooks) {
        if (!loaded) return LOADING;
        if (!glass) return DISABLED;
        if (!hooks) return UNAVAILABLE;
        return snapshot();
    }

    static String describe(int code) {
        if (code == LOADING) return "已连接系统界面，正在加载设置，请稍后再试";
        if (code == DISABLED) return "已连接系统界面，通知液态玻璃开关尚未同步";
        if (code == UNAVAILABLE) return "已连接系统界面，悬浮通知绘制接口未就绪";
        if (code == 0) return "已连接系统界面，尚未识别到悬浮通知。请在桌面收到一条后再试";
        String route = switch (code & 15) {
            case ROW -> "通知行";
            case CARD -> "卡片背景";
            case DEDICATED -> "独立悬浮背景";
            case PUSH_VIEW -> "推送视图";
            case PUSH_DRAWABLE -> "推送背景";
            case LANDSCAPE -> "横屏悬浮窗";
            default -> null;
        };
        if (route == null) return "无法识别绘制状态，点此重试";
        if ((code & MEASURED) == 0) return route + " · 未取得可见区域";
        if ((code & LAYER) == 0) return route + " · 玻璃图层未就绪";
        if ((code & WAITING) != 0) return route + " · 窗口尚未确认，保留系统背景";
        if ((code & DECLINED) != 0) return route + " · 窗口未接收玻璃，保留系统背景";
        if ((code & BATCH) == 0) return route + " · 未收到玻璃合成区域";
        if ((code & FILL) == 0 && (code & 15) != LANDSCAPE) return route + " · 底色未绘制";
        if ((code & WINDOW) != 0) return route + " · 窗口已确认玻璃提交";
        return route + " · 已提交玻璃合成区域";
    }
}
