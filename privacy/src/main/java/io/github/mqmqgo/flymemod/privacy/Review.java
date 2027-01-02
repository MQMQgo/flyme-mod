package io.github.mqmqgo.flymemod.privacy;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.LinkedHashSet;
import java.util.Set;

/** Every write requires an itemized review. Optional and high-impact rules start unchecked. */
final class Review {
    private final MainActivity activity;
    private final PrivacyApp app;
    private final Group group;
    private final boolean restore;
    private final Protection.Snapshot state;
    private final Set<Rule> selected = new LinkedHashSet<>();
    private final LinearLayout body;
    private Button confirm;
    private CheckBox remove;

    Review(MainActivity activity, PrivacyApp app, Group group, boolean restore) {
        this.activity = activity;
        this.app = app;
        this.group = group;
        this.restore = restore;
        this.state = app.snapshot();
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(activity.dp(22), activity.dp(10), activity.dp(22), activity.dp(8));
    }

    AlertDialog create() {
        String title = restore ? "恢复更改" : group == null ? "常规防护" : group.title;
        if (restore) {
            text("回到本应用修改前的状态。已手动改动的项目保留现状，只清除该项记录。无法核对的记录会保留。", false);
        } else if (group == null) {
            text("仅应用勾选的项目。可取消任何一项。下方不会改动后台运行、系统更新、定位或 Hosts。", false);
        }
        boolean choices = false;
        boolean hasSaved = false;
        for (Group section : Group.values()) {
            if (group != null && section != group || !restore && group == null && !section.basic) continue;
            boolean heading = false;
            for (Rule rule : Rule.ALL) {
                if (rule.group() != section || restore && !state.saved().containsKey(rule)) continue;
                boolean available = restore ? state.canRestore(rule) : state.canApply(rule);
                boolean optional = state.get(rule).status() == Reading.Status.OPTIONAL;
                if (!restore && group == null && (!available || optional)) continue;
                if (!heading) {
                    if (group == null) text(section.title, true);
                    if (!restore) text(section.warning, false);
                    heading = true;
                }
                if (state.saved().containsKey(rule)) hasSaved = true;
                item(rule, available, restore || (section.basic && !optional));
                choices |= available;
            }
        }
        if (group == Group.HOSTS && !restore) domains();
        if (group == Group.LOCATION && !restore) {
            action("在系统设置中管理查找手机", v -> activity.open(new Intent(Settings.ACTION_SETTINGS)));
        }
        if (group == Group.CARRIER && !restore && choices) carrierOption();
        if (group != null && hasSaved && !restore) {
            action("恢复此组的更改", v -> activity.review(group, true));
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(body);
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(title).setView(scroll).setNegativeButton(choices ? "取消" : "完成", null);
        if (choices) builder.setPositiveButton("确认", null);
        AlertDialog dialog = builder.create();
        if (choices) dialog.setOnShowListener(d -> {
            confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            confirm.setFilterTouchesWhenObscured(true);
            confirm.setOnClickListener(v -> {
                if (app.busy() || selected.isEmpty() || state != app.snapshot()) {
                    dialog.dismiss();
                    return;
                }
                dialog.dismiss();
                if (remove != null && remove.isChecked()) {
                    activity.show(new AlertDialog.Builder(activity).setTitle("确认从机主用户移除？")
                            .setMessage("仅移除所选的 " + selected.size() + " 个预装自注册应用，保留数据和系统分区中的安装包。"
                                    + "可能影响运营商自动配置。系统更新后若安装包被移除，将无法恢复。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("保留数据并移除", (alert, i) -> run(true)).create());
                } else {
                    run(false);
                }
            });
            updateButton();
        });
        return dialog;
    }

    private void run(boolean removeCarrier) {
        if (state != app.snapshot() || app.busy()) return;
        app.run(selected, restore, removeCarrier);
        activity.scrollToResult();
    }

    private void updateButton() {
        if (confirm == null) return;
        confirm.setEnabled(!selected.isEmpty());
        String action = restore ? "确认恢复" : remove != null && remove.isChecked() ? "确认移除" : "确认应用";
        confirm.setText(activity.getString(R.string.selection_count, action, selected.size()));
    }

    private void item(Rule rule, boolean available, boolean checked) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, activity.dp(10), 0, activity.dp(10));
        row.setMinimumHeight(activity.dp(54));
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(label(rule.title(), true));
        String detail = state.status(rule);
        if (restore && state.canRestore(rule)) {
            Change change = state.saved().get(rule);
            if (!state.get(rule).matches(change.target())) detail = "保留现状并清除该项记录";
            else detail = "恢复为" + previous(change);
        } else if (available && state.get(rule).status() == Reading.Status.OPTIONAL) {
            detail = rule.kind() == Rule.Kind.LIST ? "未设值，勾选后写入空列表" : "未设值，勾选后写入关闭值";
        }
        TextView description = label(detail + "\n" + rule.detail(), false);
        description.setTextSize(12);
        description.setPadding(0, activity.dp(3), 0, 0);
        column.addView(description);
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        row.setTag(rule);
        if (available) {
            CheckBox box = new CheckBox(activity);
            box.setContentDescription(rule.title() + "，" + detail);
            box.setChecked(checked);
            box.setFilterTouchesWhenObscured(true);
            if (checked) selected.add(rule);
            box.setOnCheckedChangeListener((view, value) -> {
                if (value) selected.add(rule);
                else selected.remove(rule);
                if (remove != null && !canRemove()) remove.setChecked(false);
                if (remove != null) remove.setEnabled(canRemove());
                updateButton();
            });
            row.addView(box);
            row.setFilterTouchesWhenObscured(true);
            row.setOnClickListener(v -> box.toggle());
            row.setBackgroundResource(android.R.drawable.list_selector_background);
        }
        body.addView(row);
    }

    private static String previous(Change change) {
        if (change.original().equals(Rule.ABSENT)) return "系统未设值";
        return switch (change.rule().kind()) {
            case PACKAGE, SERVICE -> change.original().equals("default") ? "系统默认" : "启用";
            case SWITCH -> "开启";
            case LIST -> "原定位例外列表";
            case APP_OP -> change.original().equals("allow") ? "允许" : "系统默认";
            case HOST_FILE -> "系统 Hosts，同时关闭开机挂载";
        };
    }

    private boolean canRemove() {
        return !selected.isEmpty() && selected.stream().allMatch(rule -> state.get(rule).removable());
    }

    private void carrierOption() {
        remove = new CheckBox(activity);
        remove.setText(R.string.carrier_remove);
        remove.setMinHeight(activity.dp(52));
        remove.setFilterTouchesWhenObscured(true);
        remove.setEnabled(canRemove());
        remove.setOnCheckedChangeListener((v, checked) -> updateButton());
        body.addView(remove);
        text("仅支持未更新过的预装包。其他情况建议保留默认的停用方式。", false);
    }

    private void domains() {
        text("本次挂载重启后失效。需要持续生效时，可以在挂载成功后开启开机挂载。", false);
        TextView list = label(String.join("\n", app.hosts().domains), false);
        list.setVisibility(View.GONE);
        String show = "查看 " + app.hosts().domains.size() + " 条域名规则";
        action(show, view -> {
            boolean expand = list.getVisibility() == View.GONE;
            list.setVisibility(expand ? View.VISIBLE : View.GONE);
            ((Button) view).setText(expand ? "收起域名规则" : show);
        });
        body.addView(list);
    }

    private void action(String text, View.OnClickListener click) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setText(text);
        button.setTextColor(activity.getColor(R.color.accent));
        button.setOnClickListener(click);
        body.addView(button);
    }

    private TextView label(String value, boolean heading) {
        TextView text = new TextView(activity);
        text.setText(value);
        text.setTextSize(heading ? 16 : 14);
        text.setTextColor(activity.getColor(heading ? R.color.ink : R.color.muted));
        if (heading) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    private void text(String value, boolean heading) {
        TextView text = label(value, heading);
        text.setPadding(0, activity.dp(heading ? 14 : 6), 0, activity.dp(6));
        body.addView(text);
    }
}
