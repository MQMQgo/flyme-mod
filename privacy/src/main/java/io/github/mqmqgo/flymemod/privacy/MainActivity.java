package io.github.mqmqgo.flymemod.privacy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Shader;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.stream.Collectors;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

public final class MainActivity extends Activity {
    private PrivacyApp app;
    private TextView status, summary, outcome;
    private Button scan, quick, restore, autoMount;
    private final Map<Group, View> rows = new EnumMap<>(Group.class);
    private final Runnable render = this::render;
    private Group pending;
    private AlertDialog dialog;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        app = (PrivacyApp) getApplication();
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.main);
        findViewById(R.id.scroll).setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int gutter = Math.max(0, (view.getWidth() - bars.left - bars.right - dp(560)) / 2);
            view.setPadding(bars.left + gutter, bars.top, bars.right + gutter, bars.bottom);
            return insets;
        });
        status = findViewById(R.id.status);
        summary = findViewById(R.id.summary);
        outcome = findViewById(R.id.outcome);
        scan = findViewById(R.id.scan);
        quick = findViewById(R.id.quick);
        restore = findViewById(R.id.restore);
        autoMount = findViewById(R.id.auto_mount);
        scan.setOnClickListener(v -> app.scan());
        quick.setOnClickListener(v -> review(null, false));
        restore.setOnClickListener(v -> review(null, true));
        autoMount.setOnClickListener(v -> changeAutoMount());
        findViewById(R.id.about).setOnClickListener(v -> about());
        findViewById(R.id.basic).setClipToOutline(true);
        findViewById(R.id.advanced).setClipToOutline(true);
        for (Group group : Group.values()) addGroup(group);
    }

    @Override protected void onStart() {
        super.onStart();
        app.observe(render);
    }

    @Override protected void onStop() {
        app.remove(render);
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }

    int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static int icon(Group group) {
        return switch (group) {
            case REPORTS -> R.drawable.ic_report;
            case CARRIER -> R.drawable.ic_carrier;
            case DIAGNOSTICS -> R.drawable.ic_diagnostics;
            case TRACKING -> R.drawable.ic_tracking;
            case BACKGROUND -> R.drawable.ic_background;
            case UPDATES -> R.drawable.ic_updates;
            case LOCATION -> R.drawable.ic_location;
            case HOSTS -> R.drawable.ic_hosts;
        };
    }

    private void addGroup(Group group) {
        LinearLayout parent = findViewById(group.basic ? R.id.basic : R.id.advanced);
        if (parent.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(getColor(R.color.rule));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, 1);
            params.setMarginStart(dp(66));
            parent.addView(line, params);
        }
        View row = getLayoutInflater().inflate(R.layout.group, parent, false);
        row.setTag(group);
        ((ImageView) row.findViewById(R.id.symbol)).setImageResource(icon(group));
        ((TextView) row.findViewById(R.id.title)).setText(group.title);
        row.setOnClickListener(v -> {
            if (app.snapshot() == null) {
                show(new AlertDialog.Builder(this).setTitle(group.title)
                        .setMessage(group.subtitle + "。\n\n" + group.warning + "\n\n扫描需要 Root 授权，只读取状态。")
                        .setPositiveButton("授权并扫描", (d, i) -> {
                            pending = group;
                            app.scan();
                        }).setNegativeButton("取消", null).create());
            } else review(group, false);
        });
        rows.put(group, row);
        parent.addView(row);
    }

    private void render() {
        Protection.Snapshot state = app.snapshot();
        boolean busy = app.busy();
        int basic = 0, ready = 0, protectedCount = 0, errors = 0;
        boolean restart = false;
        for (var row : rows.entrySet()) {
            Group group = row.getKey();
            View view = row.getValue();
            view.setEnabled(!busy);
            TextView detail = view.findViewById(R.id.detail);
            detail.setTextColor(getColor(R.color.muted));
            if (state == null) {
                detail.setText(group.subtitle);
                continue;
            }
            int available = 0, done = 0, unknown = 0, optional = 0, skipped = 0;
            boolean pendingRestart = false;
            for (Rule rule : Rule.ALL) {
                if (rule.group() != group) continue;
                switch (state.get(rule).status()) {
                    case AVAILABLE -> { if (state.canApply(rule)) available++; else unknown++; }
                    case PROTECTED -> done++;
                    case PENDING_RESTART -> pendingRestart = true;
                    case ERROR -> unknown++;
                    case SKIPPED -> skipped++;
                    case OPTIONAL -> optional++;
                }
            }
            ready += available;
            if (group.basic) basic += available;
            protectedCount += done;
            errors += unknown;
            restart |= pendingRestart;
            if (pendingRestart) {
                detail.setText(state.get(Rule.DIAGNOSTIC).text());
            } else if (group == Group.HOSTS) {
                detail.setText(state.status(Rule.HOST));
            } else {
                String text = available > 0 ? available + " 项可调整" : "";
                if (unknown > 0) text = join(text, unknown + " 项待核对");
                if (done > 0 && (unknown == 0 || available == 0)) text = join(text, done + " 项已限制");
                if (text.isEmpty()) text = optional > 0 ? optional + " 项未设值" : skipped + " 项已跳过";
                detail.setText(text);
            }
            if (pendingRestart || unknown > 0) detail.setTextColor(getColor(R.color.caution));
            else if (available == 0 && done > 0) detail.setTextColor(getColor(R.color.positive));
        }
        findViewById(R.id.progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        findViewById(R.id.actions).setVisibility(busy ? View.GONE : View.VISIBLE);
        scan.setText(state == null ? (app.error() ? "重试扫描" : "授权并扫描") : "重新扫描");
        scan.setBackgroundResource(basic > 0 ? R.drawable.secondary : R.drawable.action);
        scan.setTextColor(basic > 0 ? getColor(R.color.accent) : android.graphics.Color.WHITE);
        quick.setVisibility(basic > 0 ? View.VISIBLE : View.GONE);
        quick.setText(getString(R.string.quick, basic));
        if (busy) {
            status.setText(app.message());
            summary.setText(R.string.root_prompt);
        } else if (state == null) {
            status.setText(app.error() ? "需要重新扫描" : "检查隐私设置");
            summary.setText(app.error() ? app.message() : "扫描只读取本机状态，需要 Root 授权");
        } else {
            status.setText(ready == 0 ? "扫描完成" : ready + " 项可调整");
            String info = protectedCount + " 项已限制";
            if (errors > 0) info = join(info, errors + " 项待核对");
            summary.setText(restart ? state.get(Rule.DIAGNOSTIC).text()
                    : errors > 0 ? info : join(info, "点按分组查看详情"));
        }
        outcome.setVisibility(!busy && state != null && !app.message().isEmpty() ? View.VISIBLE : View.GONE);
        outcome.setText(app.message());
        outcome.setTextColor(getColor(app.error() ? R.color.caution : R.color.positive));
        int saved = state == null ? 0 : state.saved().size();
        restore.setVisibility(!busy && saved > 0 ? View.VISIBLE : View.GONE);
        restore.setText(getString(R.string.restore, saved));
        boolean mounted = state != null && state.saved().containsKey(Rule.HOST)
                && state.get(Rule.HOST).matches("on");
        boolean auto = app.autoMount();
        autoMount.setVisibility(!busy && (mounted || auto) ? View.VISIBLE : View.GONE);
        autoMount.setText(auto ? "关闭开机挂载 Hosts" : "开启开机挂载 Hosts");
        if (!busy && pending != null) {
            Group next = pending;
            pending = null;
            if (state != null) review(next, false);
        }
    }

    private static String join(String text, String part) {
        return text.isEmpty() ? part : text + " · " + part;
    }

    void review(Group group, boolean undo) {
        if (app.busy() || app.snapshot() == null) return;
        show(new Review(this, app, group, undo).create());
    }

    void show(AlertDialog next) {
        if (dialog != null) dialog.dismiss();
        dialog = next;
        next.show();
    }

    void scrollToResult() {
        ScrollView scroll = findViewById(R.id.scroll);
        scroll.post(() -> scroll.smoothScrollTo(0, 0));
    }

    private void changeAutoMount() {
        boolean enable = !app.autoMount();
        String text = enable ? "手机重启后会请求 Root，仅重新挂载本应用的域名清单。若有其他 Hosts 挂载则跳过。"
                : "本次挂载将保留至下次重启。要立即取消，请在域名拦截中恢复更改。";
        show(new AlertDialog.Builder(this).setTitle(autoMount.getText()).setMessage(text)
                .setNegativeButton("取消", null)
                .setPositiveButton(enable ? "开启" : "关闭", (d, i) -> {
                    if (app.setAutoMount(enable)) render();
                }).create());
    }

    private void about() {
        View view = getLayoutInflater().inflate(R.layout.about, null);
        ((TextView) view.findViewById(R.id.about_version))
                .setText(getString(R.string.about_version, BuildConfig.VERSION_NAME));
        contributor(view.findViewById(R.id.maintainer), R.string.mqmqgo_name,
                R.string.about_maintainer, R.drawable.mqmqgo_avatar, R.string.mqmqgo_url);
        contributor(view.findViewById(R.id.codex), R.string.codex_name,
                R.string.about_codex, R.drawable.codex_avatar, R.string.codex_url);
        contributor(view.findViewById(R.id.upstream), R.string.rikumi_name,
                R.string.about_upstream, R.drawable.rikumi_avatar, R.string.rikumi_url);
        show(new AlertDialog.Builder(this).setTitle(R.string.app_name).setView(view)
                .setPositiveButton("完成", null)
                .setNegativeButton(R.string.about_licenses, (d, i) -> license())
                .setNeutralButton("项目源码", (d, i) -> open(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/MQMQgo/flyme-mod/tree/personal/privacy"))))
                .create());
    }

    private void contributor(View row, int name, int role, int avatar, int link) {
        ImageView image = row.findViewById(R.id.symbol);
        int size = getResources().getDimensionPixelSize(R.dimen.contributor_avatar_size);
        image.getLayoutParams().width = image.getLayoutParams().height = size;
        image.setBackground(null);
        image.setPadding(0, 0, 0, 0);
        // Draw the circle itself so that software canvases and screenshots match the hardware view.
        Bitmap source = BitmapFactory.decodeResource(getResources(), avatar);
        Bitmap icon = Bitmap.createScaledBitmap(source, size, size, true);
        ShapeDrawable circle = new ShapeDrawable(new OvalShape());
        circle.setIntrinsicWidth(size);
        circle.setIntrinsicHeight(size);
        circle.getPaint().setShader(new BitmapShader(icon, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        image.setImageDrawable(circle);
        ((TextView) row.findViewById(R.id.title)).setText(name);
        ((TextView) row.findViewById(R.id.detail)).setText(role);
        row.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(link)))));
    }

    void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException failure) {
            Toast.makeText(this, "请在系统设置或浏览器中手动打开", Toast.LENGTH_SHORT).show();
        }
    }

    private String readLicense(String fileName) throws IOException {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                getAssets().open("licenses/" + fileName), StandardCharsets.UTF_8))) {
            return input.lines().collect(Collectors.joining("\n"));
        }
    }

    private void license() {
        try {
            String license = "Flyme Mod · Rikumi Yu\n\n" + readLicense("flyme-mod-MIT")
                    + "\n\nLobe Icons · Codex\n\n" + readLicense("lobe-icons-MIT");
            show(new AlertDialog.Builder(this).setTitle(R.string.about_licenses).setMessage(license)
                    .setPositiveButton("完成", null).create());
        } catch (IOException e) {
            Toast.makeText(this, "未能读取许可证", Toast.LENGTH_SHORT).show();
        }
    }
}
