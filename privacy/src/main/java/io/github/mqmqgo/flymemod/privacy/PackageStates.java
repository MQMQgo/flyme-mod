package io.github.mqmqgo.flymemod.privacy;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.UserManager;
import java.io.IOException;

import static android.content.pm.PackageManager.*;

/** Ask PackageManager for the exact owner-user state, including default vs explicitly enabled. */
final class PackageStates implements Phone.Packages {
    private static final int FLAGS = MATCH_DISABLED_COMPONENTS | MATCH_DIRECT_BOOT_AWARE
            | MATCH_DIRECT_BOOT_UNAWARE | MATCH_UNINSTALLED_PACKAGES;
    private final Context context;
    private final PackageManager pm;

    PackageStates(Context context) {
        this.context = context;
        this.pm = context.getPackageManager();
    }

    @Override public void checkUser() throws IOException {
        if (!context.getSystemService(UserManager.class).isSystemUser()) {
            throw new IOException("只支持手机机主用户，未访问其他用户的设置");
        }
        if (!"meizu".equalsIgnoreCase(Build.MANUFACTURER) && !"meizu".equalsIgnoreCase(Build.BRAND)) {
            try {
                if (system(pm.getApplicationInfo("com.meizu.flyme.launcher", FLAGS))) return;
            } catch (NameNotFoundException | SecurityException ignored) {
                // No system Flyme launcher.
            }
            throw new IOException("未识别到魅族或 Flyme 系统，已停止操作");
        }
    }

    private static boolean system(ApplicationInfo info) {
        return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    @Override public Reading inspect(Rule rule) {
        try {
            ApplicationInfo info = pm.getApplicationInfo(rule.key(), FLAGS);
            if (!system(info)) return Reading.skip("非系统应用，已跳过");
            if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0) {
                return rule.kind() == Rule.Kind.PACKAGE
                        ? Reading.done(Rule.REMOVED, "机主用户已移除") : Reading.skip("机主用户未安装");
            }
            if (rule.kind() == Rule.Kind.PACKAGE) {
                boolean factory = (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
                return enabled(pm.getApplicationEnabledSetting(rule.key()), info.enabled,
                        factory && rule.group() == Group.CARRIER);
            }
            if (!info.enabled) return Reading.skip("所在应用已停用");
            if (rule.kind() == Rule.Kind.SERVICE) {
                ComponentName name = new ComponentName(rule.key(), rule.argument());
                ServiceInfo service = pm.getServiceInfo(name, FLAGS);
                return enabled(pm.getComponentEnabledSetting(name), service.enabled, false);
            }
            // AppOps needs a separate privileged read once the system package is verified.
            return null;
        } catch (NameNotFoundException missing) {
            return Reading.skip("本机未找到");
        } catch (SecurityException | IllegalArgumentException unavailable) {
            return Reading.error("无法读取系统组件");
        }
    }

    static Reading enabled(int state, boolean enabled, boolean removable) {
        return switch (state) {
            case COMPONENT_ENABLED_STATE_DEFAULT -> enabled
                    ? new Reading(Reading.Status.AVAILABLE, "default", "默认启用", removable)
                    : Reading.done("manifest-disabled", "系统默认停用");
            case COMPONENT_ENABLED_STATE_ENABLED ->
                    new Reading(Reading.Status.AVAILABLE, "enabled", "已启用", removable);
            case COMPONENT_ENABLED_STATE_DISABLED_USER -> Reading.done(Rule.DISABLED, "机主用户已停用");
            case COMPONENT_ENABLED_STATE_DISABLED -> Reading.done("disabled", "已停用");
            case COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> Reading.done("until-used", "使用前停用");
            default -> Reading.error("无法识别启用状态");
        };
    }
}
