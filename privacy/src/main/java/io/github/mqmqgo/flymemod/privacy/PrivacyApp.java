package io.github.mqmqgo.flymemod.privacy;

import android.app.Application;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One serial worker for scans, writes, verification and boot. It survives activity recreation. */
public final class PrivacyApp extends Application {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Runnable> observers = new LinkedHashSet<>();
    private Journal journal;
    private Phone phone;
    private Protection engine;
    private Hosts hosts;
    private boolean busy;
    private Protection.Snapshot snapshot;
    private String message = "";
    private boolean error;

    void observe(Runnable observer) {
        observers.add(observer);
        observer.run();
    }

    void remove(Runnable observer) {
        observers.remove(observer);
    }

    Protection.Snapshot snapshot() { return snapshot; }
    String message() { return message; }
    boolean error() { return error; }
    boolean busy() { return busy; }
    Hosts hosts() { return hosts; }

    private void initialize() throws IOException {
        if (engine != null) return;
        hosts = Hosts.load(this);
        journal = new Journal(getNoBackupFilesDir());
        phone = new Phone(new PackageStates(this), RootShell::run, hosts);
        engine = new Protection(journal, phone);
    }

    void scan() {
        run(Set.of(), false, false);
    }

    void run(Set<Rule> selected, boolean restore, boolean removeCarrier) {
        if (busy) return;
        Protection.Snapshot preview = snapshot;
        boolean scanning = selected.isEmpty();
        if (!scanning && preview == null) return;
        Set<Rule> requested = Set.copyOf(selected);
        if (restore && requested.contains(Rule.HOST) && !setAutoMount(false)) return;
        busy = true;
        error = false;
        message = scanning ? "正在读取系统状态…" : "正在核对并" + (restore ? "恢复" : "应用") + "更改…";
        observers.forEach(Runnable::run);
        worker.execute(() -> {
            try {
                initialize();
                if (scanning) {
                    Protection.Snapshot result = engine.scan();
                    main.post(() -> finish(result, "", false));
                } else {
                    Protection.Result result = engine.apply(preview, requested, restore, removeCarrier);
                    main.post(() -> finish(result.snapshot(), result.message(restore), result.failed() > 0));
                }
            } catch (IOException | RuntimeException failure) {
                String detail = failure instanceof IOException ? failure.getMessage() : "无法访问系统服务，请重试";
                main.post(() -> finish(null, scanning ? detail : detail + "。更改未核实，请重新扫描", true));
            }
        });
    }

    private void finish(Protection.Snapshot result, String status, boolean failed) {
        busy = false;
        snapshot = result;
        message = status;
        error = failed;
        observers.forEach(Runnable::run);
    }

    boolean autoMount() {
        return getPackageManager().getComponentEnabledSetting(new ComponentName(this, HostsBootReceiver.class))
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    boolean setAutoMount(boolean enabled) {
        if (enabled && (snapshot == null || !snapshot.saved().containsKey(Rule.HOST)
                || !snapshot.get(Rule.HOST).matches("on"))) return false;
        try {
            if (autoMount() != enabled) {
                getPackageManager().setComponentEnabledSetting(new ComponentName(this, HostsBootReceiver.class),
                        enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
            }
            return true;
        } catch (SecurityException | IllegalArgumentException unavailable) {
            finish(snapshot, "无法调整开机挂载，请检查系统限制", true);
            return false;
        }
    }

    void boot(Runnable complete) {
        if (busy || !autoMount()) {
            complete.run();
            return;
        }
        worker.execute(() -> {
            try {
                initialize();
                if (autoMount() && journal.read().containsKey(Rule.HOST)) phone.remountAtBoot();
            } catch (IOException | RuntimeException ignored) {
                // Never retry without interaction. The next scan reports the actual live mount.
            } finally {
                complete.run();
            }
        });
    }
}
