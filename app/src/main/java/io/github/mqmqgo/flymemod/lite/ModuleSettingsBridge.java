package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

public final class ModuleSettingsBridge extends Application {
    static final String REMOTE_FILE = "module_settings";
    private final Set<XposedService> services = new CopyOnWriteArraySet<>();
    private final Set<Runnable> serviceObservers = new CopyOnWriteArraySet<>();
    public List<XposedService> xposedServices() { return new ArrayList<>(services); }
    public void addServiceObserver(Runnable observer) { serviceObservers.add(observer); }
    public void removeServiceObserver(Runnable observer) { serviceObservers.remove(observer); }
    private void notifyServicesChanged() { serviceObservers.forEach(Runnable::run); }
    private static final Set<String> REMOTE_SWITCHES = new HashSet<>(Arrays.asList(
            ModuleSettings.FIX_MEDIA_STARTUP, ModuleSettings.LAUNCHER_EXTRA_ROW,
            ModuleSettings.HEYMELODY_NOISE_CONTROL, ModuleSettings.EARPHONE_NOISE_CONTROL,
            ModuleSettings.STATUS_BAR_LYRIC_AVOID, ModuleSettings.SYSTEM_ICON_PACK));
    private SharedPreferences local;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        if (key == null || REMOTE_SWITCHES.contains(key)) publish();
    };

    @Override public void onCreate() {
        super.onCreate();
        local = ModuleSettings.preferences(this);
        local.registerOnSharedPreferenceChangeListener(changes);
        HomeControlsTileSettings.sync(this);
        SystemIconPackStore.get(this);
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService service) {
                services.add(service);
                publish();
                notifyServicesChanged();
            }
            @Override public void onServiceDied(XposedService service) {
                services.remove(service);
                notifyServicesChanged();
            }
        });
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        SystemIconPackStore.get(this).rebuild();
    }

    void publishNow() {
        if (local == null) local = ModuleSettings.preferences(this);
        publish();
    }

    private void publish() {
        for (XposedService service : services) {
            try {
                SharedPreferences remote = service.getRemotePreferences(REMOTE_FILE);
                SharedPreferences.Editor editor = remote.edit();
                boolean dirty = false;
                for (String key : REMOTE_SWITCHES) {
                    boolean value = local.getBoolean(key, false);
                    if (remote.contains(key) && remote.getBoolean(key, false) == value) continue;
                    editor.putBoolean(key, value);
                    dirty = true;
                }
                if (dirty) editor.commit();
            } catch (RuntimeException error) {
                Log.e("FlymeMod", "Cannot publish module settings", error);
            }
        }
    }
}
