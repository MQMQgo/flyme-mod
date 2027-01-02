package io.github.mqmqgo.flymemod.lite;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

public final class HomeControlsTileSettings {
    public static final String SERVICE = BuildConfig.APPLICATION_ID + ".HomeControlsTileService";

    public static void sync(Context context) {
        PackageManager pm = context.getPackageManager();
        ComponentName service = new ComponentName(context.getPackageName(), SERVICE);
        int current = pm.getComponentEnabledSetting(service);
        if (current != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
            pm.setComponentEnabledSetting(service, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP);
        }
    }
}
