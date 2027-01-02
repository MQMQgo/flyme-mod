package io.github.mqmqgo.flymemod.privacy;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only called with rules from Rule.ALL. Shell output is data, never a command. */
final class Commands {
    static String checkRemoved(Rule rule) {
        if (rule.group() != Group.CARRIER) throw new IllegalArgumentException();
        return "all=$(pm list packages -s -u --user 0 " + rule.key() + ") && "
                + "installed=$(pm list packages -s --user 0 " + rule.key() + ") && "
                + "[ \"$all\" = 'package:" + rule.key() + "' ] && [ -z \"$installed\" ] && echo removed";
    }

    static String query(Rule rule) {
        return switch (rule.kind()) {
            case APP_OP -> "cmd appops get --user 0 " + rule.key() + " " + rule.argument();
            case SWITCH, LIST -> "settings --user 0 get " + rule.argument() + " " + rule.key();
            default -> throw new IllegalArgumentException("Not a shell value");
        };
    }

    static Reading parse(Rule rule, RootShell.Output result) {
        if (!result.ok()) return Reading.error("系统拒绝读取");
        String value = result.body();
        if (rule.kind() == Rule.Kind.APP_OP) return op(rule, value);
        if (Rule.ABSENT.equals(value)) {
            return new Reading(Reading.Status.OPTIONAL, value, "系统未设值，默认跳过", false);
        }
        if (rule.kind() == Rule.Kind.LIST && value.isEmpty()) return Reading.done("", "例外列表为空");
        if (rule.kind() == Rule.Kind.SWITCH && value.equals("0")) return Reading.done("0", "已关闭");
        if (!rule.validOriginal(value)) return Reading.error("无法识别当前值");
        return Reading.open(value, rule.kind() == Rule.Kind.LIST ? "存在定位例外" : "已开启");
    }

    private static Reading op(Rule rule, String text) {
        // A UID policy has priority over the package mode and may apply to other apps too.
        if (text.contains("Uid mode:") || text.contains("UID mode:")) {
            return Reading.skip("由共享 UID 策略控制，已跳过");
        }
        String name = Pattern.quote(rule.argument());
        Matcher mode = Pattern.compile("(?m)^\\s*" + name + ":\\s*([a-z_]+)(?:;.*)?$").matcher(text);
        String value;
        if (mode.find()) {
            value = mode.group(1);
            if (mode.find()) return Reading.error("存在多个运行策略");
        } else if (text.trim().matches("No operations\\.?\\s*(Default mode: allow)?")) {
            // Both RUN_* ops have MODE_ALLOWED as their platform default.
            value = "allow";
        } else {
            return Reading.error("无法读取后台策略");
        }
        return switch (value) {
            case "allow", "default" -> Reading.open(value, "后台运行未限制");
            case "ignore", "deny", "errored", "foreground" -> Reading.done(value, "已有限制");
            default -> Reading.error("无法识别后台策略");
        };
    }

    static String update(Change change, boolean restore) {
        Rule rule = change.rule();
        String value = change.to(restore);
        return switch (rule.kind()) {
            case PACKAGE, SERVICE -> packageUpdate(change, restore);
            case APP_OP -> "cmd appops set --user 0 " + rule.key() + " " + rule.argument() + " " + value;
            case SWITCH, LIST -> {
                String key = rule.argument() + " " + rule.key();
                String expected = quote(change.from(restore));
                String edit = value.equals(Rule.ABSENT) ? "delete " + key : "put " + key + " " + quote(value);
                // Avoid overwriting an edit made after the last scan, even within a long batch.
                yield "old=$(" + query(rule) + ") && [ \"$old\" = " + expected
                        + " ] && settings --user 0 " + edit;
            }
            case HOST_FILE -> throw new IllegalArgumentException("Hosts must run in the global namespace");
        };
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String packageUpdate(Change change, boolean restore) {
        Rule rule = change.rule();
        String key = rule.key();
        boolean service = rule.kind() == Rule.Kind.SERVICE;
        String target = service ? key + "/" + rule.argument() : key;
        boolean removal = change.target().equals(Rule.REMOVED);
        if (!restore && removal) return "pm uninstall -k --user 0 " + key;
        String action;
        if (restore) action = change.original().equals("default") ? "default-state" : "enable";
        else action = service ? "disable" : "disable-user";
        String install = removal ? "cmd package install-existing --user 0 --wait " + key + " && " : "";
        return install + "pm " + action + " --user 0 " + target;
    }

    private Commands() {}
}
