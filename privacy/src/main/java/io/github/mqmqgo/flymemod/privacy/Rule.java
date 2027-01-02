package io.github.mqmqgo.flymemod.privacy;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static io.github.mqmqgo.flymemod.privacy.Group.*;

/**
 * Closed list adapted from Rikumi's Flyme Mod 1.9.0 (MIT). No user, broadcast, backup
 * or root shell output can add command targets. Stable ids survive rule reordering.
 */
record Rule(Group group, Kind kind, String title, String key, String argument) {
    enum Kind { PACKAGE, SERVICE, APP_OP, SWITCH, LIST, HOST_FILE }

    static final String REMOVED = "removed";
    static final String ABSENT = "null";
    static final String DISABLED = "disabled-user";
    static final Rule HOST = new Rule(HOSTS, Kind.HOST_FILE, "统计与广告域名", "hosts", "");
    static final Rule DIAGNOSTIC = pkg(DIAGNOSTICS, "通信诊断", "com.meizu.commdiagnostic");
    static final List<Rule> ALL = catalog();
    private static final Pattern PACKAGE = Pattern.compile("android|[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z0-9_]+)++");

    private static boolean packageList(String input) {
        if (input.length() > 4096) return false;
        if (ABSENT.equals(input)) return true;
        for (String item : input.split(",", -1)) {
            if (!PACKAGE.matcher(item.trim()).matches()) return false;
        }
        return true;
    }

    String id() {
        return kind + "/" + key + "/" + argument;
    }

    String detail() {
        return switch (kind) {
            case PACKAGE -> key;
            case SERVICE -> key + "/" + argument;
            case APP_OP -> key + " · " + argument;
            case SWITCH, LIST -> argument + " / " + key;
            case HOST_FILE -> "/system/etc/hosts";
        };
    }

    String target() {
        return switch (kind) {
            case PACKAGE -> DISABLED;
            case SERVICE -> "disabled";
            case APP_OP -> "ignore";
            case SWITCH -> "0";
            case LIST -> "";
            case HOST_FILE -> "on";
        };
    }

    boolean validTarget(String value) {
        return target().equals(value) || (group == CARRIER && REMOVED.equals(value));
    }

    boolean validOriginal(String value) {
        if (value == null) return false;
        return switch (kind) {
            case PACKAGE, SERVICE -> value.equals("default") || value.equals("enabled");
            case APP_OP -> value.equals("allow") || value.equals("default");
            case SWITCH -> value.equals("1") || value.equals(ABSENT);
            case LIST -> packageList(value);
            case HOST_FILE -> value.equals("off");
        };
    }

    private static List<Rule> catalog() {
        List<Rule> list = new ArrayList<>();
        list.add(toggle(REPORTS, "用户体验数据收集", "system", "meizu_data_collection"));
        list.add(toggle(REPORTS, "系统日志收集", "system", "meizu_log_collection"));
        list.add(toggle(REPORTS, "桌面应用推荐", "system", "desktop_app_recommend"));
        list.add(toggle(REPORTS, "性能云配置更新", "system", "meizu_perf_config_update"));
        list.add(toggle(REPORTS, "应用错误上报", "global", "send_action_app_error"));
        list.add(toggle(REPORTS, "应用启动记录", "global", "activity_starts_logging_enabled"));
        list.add(toggle(REPORTS, "应用安装包上传", "global", "upload_apk_enable"));

        list.add(pkg(CARRIER, "运营商自注册", "com.meizu.regservice"));
        list.add(pkg(CARRIER, "电信用量统计", "com.flyme.telecom.usagedata.service"));
        list.add(DIAGNOSTIC);
        list.add(pkg(DIAGNOSTICS, "日志报告", "com.meizu.logreport"));
        list.add(pkg(DIAGNOSTICS, "数据服务", "com.meizu.dataservice"));
        list.add(pkg(DIAGNOSTICS, "问题反馈", "com.meizu.feedback"));
        list.add(pkg(DIAGNOSTICS, "用户建议", "com.meizu.suggestion"));
        list.add(pkg(DIAGNOSTICS, "高通数据收集", "com.qti.qcc"));
        list.add(pkg(DIAGNOSTICS, "高通设备统计", "com.qualcomm.qti.devicestatisticsservice"));
        list.add(pkg(DIAGNOSTICS, "高通负载分类", "com.qualcomm.qti.workloadclassifier"));

        list.add(service("云广告", "com.meizu.cloud", ".ad.AdService"));
        list.add(service("推送统计", "com.meizu.cloud", ".tracker.PushTrackerService"));
        list.add(service("系统设置埋点", "com.android.settings",
                "com.meizu.settings.utils.burypoint.services.BuryPointServices"));
        list.add(service("权限管理统计", "com.android.permissioncontroller",
                "com.meizu.safe.newpermission.ReportJobService"));

        background(list, "One Mind", "com.meizu.alphame");
        background(list, "推送服务", "com.meizu.pps");
        background(list, "应用商店", "com.meizu.mstore");
        background(list, "云同步", "com.meizu.mzsyncservice");
        background(list, "定位服务", "com.meizu.location");

        list.add(toggle(UPDATES, "智能更新", "system", "isSmartUpdateOn"));
        list.add(pkg(UPDATES, "系统升级服务", "com.meizu.flyme.update"));
        list.add(new Rule(LOCATION, Kind.LIST, "清空后台定位节流例外",
                "location_background_throttle_package_whitelist", "global"));
        list.add(new Rule(LOCATION, Kind.LIST, "清空绕过定位开关的例外",
                "location_ignore_settings_package_whitelist", "global"));
        list.add(toggle(LOCATION, "配对设备定位", "global", "obtain_paired_device_location"));
        list.add(HOST);
        return List.copyOf(list);
    }

    private static Rule pkg(Group group, String title, String name) {
        return new Rule(group, Kind.PACKAGE, title, name, "");
    }

    private static Rule toggle(Group group, String title, String namespace, String name) {
        return new Rule(group, Kind.SWITCH, title, name, namespace);
    }

    private static Rule service(String title, String pkg, String name) {
        return new Rule(TRACKING, Kind.SERVICE, title, pkg, name.startsWith(".") ? pkg + name : name);
    }

    private static void background(List<Rule> list, String title, String pkg) {
        list.add(new Rule(BACKGROUND, Kind.APP_OP, title + " · 后台运行", pkg, "RUN_IN_BACKGROUND"));
        list.add(new Rule(BACKGROUND, Kind.APP_OP, title + " · 任意后台运行", pkg, "RUN_ANY_IN_BACKGROUND"));
    }
}
