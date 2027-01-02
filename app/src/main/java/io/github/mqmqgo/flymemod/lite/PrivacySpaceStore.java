package io.github.mqmqgo.flymemod.lite;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Flyme stores primary packages as bare names and clones with a suffix such as ":1". */
final class PrivacySpaceStore {
    static final String KEY_PRIVATE_PKG_LIST = "private_pkg_list";
    static final String KEY_PRIVATE_MODE = "mz_private_mode";
    static final String KEY_PRIVATE_MODE_RUNNING = "mz_private_mode_running";

    static final Uri URI_PRIVATE_PKG_LIST = Settings.Global.getUriFor(KEY_PRIVATE_PKG_LIST);
    static final Uri URI_PRIVATE_MODE = Settings.Global.getUriFor(KEY_PRIVATE_MODE);
    static final Uri URI_PRIVATE_MODE_RUNNING = Settings.Global.getUriFor(KEY_PRIVATE_MODE_RUNNING);

    private static final String PACKAGE_PATTERN = "[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+";
    private static final String ACTION_PRIVACY_MODE_SETTINGS = "flyme.intent.action.PRIVACY_MODE_SETTINGS";
    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private static final String PRIVACY_SETTINGS_ACTIVITY =
            "com.meizu.settings.secretsmode.FlymeSecretModeDevicePasswordActivity";

    private PrivacySpaceStore() {}

    static void openPrivacySpaceSettings(Context context) {
        if (context == null) return;
        Toast.makeText(context, "请先启用隐私空间", Toast.LENGTH_SHORT).show();
        Intent intent = new Intent(ACTION_PRIVACY_MODE_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(intent);
        } catch (RuntimeException ignored) {
            try {
                Intent fallback = new Intent()
                        .setClassName(SETTINGS_PACKAGE, PRIVACY_SETTINGS_ACTIVITY)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                context.startActivity(fallback);
            } catch (RuntimeException ignoredAgain) {}
        }
    }

    static boolean isValidPackageName(String pkg) {
        return pkg != null && pkg.matches(PACKAGE_PATTERN);
    }

    static boolean isPrivacyModeOn(Context context) {
        if (context == null) return false;
        try {
            return Settings.Global.getInt(context.getContentResolver(), KEY_PRIVATE_MODE, 0) == 1;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static boolean isPrivacyModeRunning(Context context) {
        if (context == null) return false;
        try {
            ContentResolver cr = context.getContentResolver();
            return Settings.Global.getInt(cr, KEY_PRIVATE_MODE, 0) == 1
                    && Settings.Global.getInt(cr, KEY_PRIVATE_MODE_RUNNING, 0) == 1;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static Set<String> readPrimaryPackageSet(Context context) {
        if (!isPrivacyModeOn(context)) return Collections.emptySet();
        try {
            String raw = Settings.Global.getString(context.getContentResolver(), KEY_PRIVATE_PKG_LIST);
            if (raw == null || raw.isEmpty()) return Collections.emptySet();
            Set<String> packages = new LinkedHashSet<>();
            for (String token : raw.split(",")) {
                String name = token.trim();
                if (isValidPackageName(name)) packages.add(name);
            }
            return Collections.unmodifiableSet(packages);
        } catch (RuntimeException ignored) {
            return Collections.emptySet();
        }
    }

    static void addPackage(Context context, String packageName) {
        if (!isValidPackageName(packageName)) throw new IllegalArgumentException("无效的包名");
        ContentResolver resolver = context.getContentResolver();
        String raw = Settings.Global.getString(resolver, KEY_PRIVATE_PKG_LIST);
        List<String> entries = new ArrayList<>();
        if (raw != null && !raw.isEmpty()) Collections.addAll(entries, raw.split(","));
        if (entries.contains(packageName)) return;
        entries.add(packageName);
        if (!Settings.Global.putString(resolver, KEY_PRIVATE_PKG_LIST, String.join(",", entries))) {
            throw new IllegalStateException("写入系统隐私空间失败");
        }
    }
}
