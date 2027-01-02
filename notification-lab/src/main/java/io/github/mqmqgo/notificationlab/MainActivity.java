package io.github.mqmqgo.notificationlab;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import static io.github.mqmqgo.notificationlab.TestNotifications.Mode;

public final class MainActivity extends Activity {
    private static final int POST = 41;
    private static final int[] OPTIONS = {R.id.single, R.id.expanded, R.id.burst, R.id.pile};
    private LabApp app;
    private RadioGroup modes;
    private Button send, delay, check;
    private CharSequence sendLabel, delayLabel;
    private boolean requesting, sendAfterGrant, delayed;
    private final Runnable observer = this::render;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = (LabApp) getApplication();
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.main);
        findViewById(R.id.scroll).setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        View page = findViewById(R.id.page);
        if (getResources().getConfiguration().screenWidthDp > 560) {
            ViewGroup.LayoutParams params = page.getLayoutParams();
            params.width = Math.round(560 * getResources().getDisplayMetrics().density);
            page.setLayoutParams(params);
        }
        if (state != null) {
            requesting = state.getBoolean("requesting");
            sendAfterGrant = state.getBoolean("sendAfterGrant");
            delayed = state.getBoolean("delayed");
        }
        modes = findViewById(R.id.modes);
        modes.check(OPTIONS[app.mode.ordinal()]);
        modes.setOnCheckedChangeListener((group, id) -> {
            for (int i = 0; i < OPTIONS.length; i++) {
                if (OPTIONS[i] == id) app.mode = Mode.values()[i];
            }
            render();
        });
        send = findViewById(R.id.send);
        delay = findViewById(R.id.delay);
        sendLabel = label(R.drawable.ic_send, R.string.send_now);
        delayLabel = label(R.drawable.ic_timer, R.string.send_delay);
        check = findViewById(R.id.check);
        send.setOnClickListener(v -> post(false));
        delay.setOnClickListener(v -> {
            if (app.active != null) app.stop(false);
            else post(true);
        });
        check.setOnClickListener(v -> app.check(null));
        findViewById(R.id.clear).setOnClickListener(v -> app.stop(true));
        findViewById(R.id.copy).setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("通知调试", app.diagnostics()));
            if (Build.VERSION.SDK_INT < 33) toast(getString(R.string.copy_done));
        });
        findViewById(R.id.permission).setOnClickListener(v -> permission(false, false));
        findViewById(R.id.channel).setOnClickListener(v -> channelSettings());
        findViewById(R.id.dnd).setOnClickListener(v -> {
            if (!open(new Intent("android.settings.ZEN_MODE_SETTINGS"))
                    && !open(new Intent(Settings.ACTION_SOUND_SETTINGS))) toast("请在系统设置中搜索「勿扰模式」");
        });
    }

    @Override protected void onStart() {
        super.onStart();
        app.observer = observer;
        app.refreshIfStale();
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && app != null && send != null) render();
    }

    @Override protected void onStop() {
        if (app.observer == observer) app.observer = null;
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("requesting", requesting);
        out.putBoolean("sendAfterGrant", sendAfterGrant);
        out.putBoolean("delayed", delayed);
        super.onSaveInstanceState(out);
    }

    private TextView text(int id, CharSequence value) {
        TextView field = findViewById(id);
        field.setText(value);
        return field;
    }

    private CharSequence label(int icon, int text) {
        if (getResources().getConfiguration().fontScale > 1.15f
                || getResources().getConfiguration().screenWidthDp < 340) return getText(text);
        Drawable glyph = getDrawable(icon);
        glyph.setBounds(0, 0, glyph.getIntrinsicWidth(), glyph.getIntrinsicHeight());
        SpannableString value = new SpannableString("\ufffc  " + getString(text));
        value.setSpan(new ImageSpan(glyph, ImageSpan.ALIGN_CENTER), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return value;
    }

    private void render() {
        String version = app.probe.version();
        text(R.id.version, version == null ? "Flyme mod 精简版 · 未安装" : "Flyme mod 精简版 " + version);
        TestNotifications sender = app.notifications;
        text(R.id.count, app.count());
        LabApp.Run run = app.active;
        boolean busy = run != null;
        for (int i = 0; i < modes.getChildCount(); i++) modes.getChildAt(i).setEnabled(!busy);
        text(R.id.hint, busy && run.remaining > 0 ? "现在可以切回桌面、其他应用或锁屏。倒计时结束后自动发送。" : app.guidance());
        send.setEnabled(!busy && !requesting);
        send.setAlpha(busy ? .72f : 1f);
        if (!busy) send.setText(sendLabel);
        else if (run.remaining > 0) send.setText(getString(R.string.countdown, run.remaining));
        else if (run.sent < run.mode.count) send.setText(getString(R.string.sending, run.sent, run.mode.count));
        else send.setText(R.string.reviewing);
        if (!busy) delay.setText(delayLabel);
        else delay.setText(run.sent == run.mode.count ? R.string.stop_check : R.string.stop);
        delay.setEnabled(!requesting);
        text(R.id.sent, app.result).setVisibility("尚未发送".equals(app.result) || (busy && run.remaining > 0)
                ? View.GONE : View.VISIBLE);
        check.setEnabled(!busy && !app.checking);
        check.setAlpha(check.isEnabled() ? 1f : .55f);
        check.setText(app.checking ? R.string.probing : R.string.probe_check);
        GlassProbe.Reading reading = app.reading;
        int color = getColor(reading == null ? R.color.primary : switch (reading.tone()) {
            case OK -> R.color.good;
            case INFO -> R.color.primary;
            case WARNING -> R.color.warn;
        });
        TextView status = text(R.id.status, reading == null ? "正在连接系统界面" : reading.title());
        status.setTextColor(color);
        status.setCompoundDrawableTintList(ColorStateList.valueOf(color));
        text(R.id.detail, reading == null ? "正在读取最近的悬浮绘制状态…" : reading.detail());
        text(R.id.when, reading == null ? "检测仅在本机进行" : app.checkedAt
                + (app.unchanged ? " · 与上次相同" : "") + " · 最近状态，无法对应到具体通知");
        boolean enabled = sender.enabled();
        text(R.id.permission_value, enabled ? "已允许" : "未开启")
                .setTextColor(getColor(enabled ? R.color.good : R.color.warn));
        ((TextView) findViewById(R.id.channel_name)).setText(app.mode == Mode.PILE ? R.string.stack_channel : R.string.channel);
        int importance = sender.importance(app.mode);
        boolean blocked = importance == NotificationManager.IMPORTANCE_NONE
                || (app.mode != Mode.PILE && importance < NotificationManager.IMPORTANCE_HIGH);
        text(R.id.channel_value, sender.channelState(app.mode)).setTextColor(getColor(blocked ? R.color.warn : R.color.muted));
        text(R.id.dnd_value, sender.dnd());
    }

    private void post(boolean later) {
        if (requesting || app.active != null) return;
        if (!app.notifications.enabled()) permission(true, later);
        else if (app.notifications.importance(app.mode) == NotificationManager.IMPORTANCE_NONE) channelSettings();
        else app.start(later);
    }

    private void permission(boolean sendOnGrant, boolean later) {
        if (requesting) return;
        if (Build.VERSION.SDK_INT >= 33 && !app.notifications.permission()
                && (!getPreferences(MODE_PRIVATE).getBoolean("asked", false)
                || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            requesting = true;
            sendAfterGrant = sendOnGrant;
            delayed = later;
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, POST);
        } else notificationSettings();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request != POST || !requesting) return;
        requesting = false;
        boolean resume = sendAfterGrant;
        sendAfterGrant = false;
        render();
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED && app.notifications.enabled()) {
            if (resume) post(delayed);
        } else toast("未允许通知，可在下方「允许通知」中开启");
    }

    private void channelSettings() {
        if (!open(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, app.mode.channel()))) notificationSettings();
    }

    private void notificationSettings() {
        if (!open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))
                && !open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)))) toast("请在系统设置中打开通知权限");
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (RuntimeException unsupported) {
            return false;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
