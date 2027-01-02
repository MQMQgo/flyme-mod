package io.github.mqmqgo.flymemod.lite;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Keep task labels, native cache entries and thumbnails owned by Quickstep. */
final class RecentTaskIconHooks {
    private final SharedPreferences settings;
    private final BiConsumer<String, Throwable> log;
    private final Class<?> task;
    private final Field key, user;
    private final Method packageName, component;

    RecentTaskIconHooks(ClassLoader loader, SharedPreferences settings, BiConsumer<String, Throwable> log)
            throws ReflectiveOperationException {
        this.settings = settings;
        this.log = log;
        task = loader.loadClass("com.android.systemui.shared.recents.model.Task");
        key = task.getField("key");
        Class<?> keyType = key.getType();
        user = keyType.getField("userId");
        packageName = keyType.getMethod("getPackageName");
        component = keyType.getMethod("getComponent");
    }

    void install(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize) {
        try {
            installCache(loader, installer, deoptimize);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.accept("Cannot attach icon pack to recent task loads", error);
        }
        try {
            installBinding(loader, installer, deoptimize);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.accept("Cannot attach icon pack to preloaded task icons", error);
        }
    }

    private boolean active() {
        return !SystemIconPackClient.isNative() && settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK, false);
    }

    private Drawable decorate(Context context, Object item, Drawable original) throws ReflectiveOperationException {
        if (item == null || original == null) return original;
        Object taskKey = key.get(item);
        if (taskKey == null) return original;
        ComponentName entry = (ComponentName) component.invoke(taskKey);
        String pkg = (String) packageName.invoke(taskKey);
        if (pkg == null && entry != null) pkg = entry.getPackageName();
        return SystemIconPackClient.decorateTask(context, pkg, entry == null ? null : entry.flattenToString(),
                user.getInt(taskKey), original);
    }

    private void installCache(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize)
            throws ReflectiveOperationException {
        Class<?> cache = loader.loadClass("com.android.quickstep.TaskIconCache");
        Field context = cache.getDeclaredField("context");
        context.setAccessible(true);
        Class<?> entry = cache.getDeclaredMethod("getCacheEntry", task).getReturnType();
        Constructor<?> replacement = entry.getConstructor(Drawable.class, String.class, String.class);
        Method icon = entry.getMethod("getIcon");
        Method label = entry.getMethod("getContentDescription");
        Method title = entry.getMethod("getTitle");
        installer.hook(cache.getName(), "getCacheEntry", chain -> {
            if (!active()) return chain.proceed();
            Object result;
            try (SystemIconPackClient.NativeScope ignored = SystemIconPackClient.nativeScope()) {
                result = chain.proceed();
            }
            if (result == null || !active()) return result;
            try {
                Drawable original = (Drawable) icon.invoke(result);
                Drawable packed = decorate((Context) context.get(chain.getThisObject()), chain.getArg(0), original);
                if (packed == original) return result;
                // getBitmapInfo would wrap our finished mask in another adaptive background.
                return replacement.newInstance(packed, label.invoke(result), title.invoke(result));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                log.accept("Cannot decorate recent task icon", error);
                return result;
            }
        }, task);
        for (Method method : cache.getDeclaredMethods()) {
            if (method.getName().startsWith("getIcon") || method.getName().equals("getCacheEntry"))
                deoptimize.accept(method);
        }
    }

    private void installBinding(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize)
            throws ReflectiveOperationException {
        // Task.icon may already exist when the module is enabled, bypassing getCacheEntry entirely.
        Class<?> view = loader.loadClass("com.android.quickstep.views.TaskView");
        Class<?> container = loader.loadClass("com.android.quickstep.views.TaskContainer");
        Method containers = view.getMethod("getTaskContainers");
        Method iconView = container.getMethod("getIconView");
        Method getTask = container.getMethod("getTask");
        Method bind = view.getDeclaredMethod("setIcon", iconView.getReturnType(), Drawable.class);
        installer.hook(view.getName(), bind.getName(), chain -> {
            if (!(chain.getArg(1) instanceof Drawable original) || !active()
                    || SystemIconPackClient.isTaskIcon(original)) return chain.proceed();
            View card = (View) chain.getThisObject();
            Object target = chain.getArg(0);
            if (target == null) return chain.proceed();
            Drawable packed = original;
            try {
                // Split cards have one icon per task. A shared desktop icon has no unique owner.
                Object match = null;
                for (Object item : (Iterable<?>) containers.invoke(card)) {
                    if (iconView.invoke(item) != target) continue;
                    if (match != null) {
                        match = null;
                        break;
                    }
                    match = item;
                }
                if (match != null) packed = decorate(card.getContext(), getTask.invoke(match), original);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                log.accept("Cannot bind cached recent task icon", error);
            }
            return packed == original ? chain.proceed() : chain.proceed(new Object[]{target, packed});
        }, bind.getParameterTypes());
        for (Method method : view.getDeclaredMethods()) {
            if (method.equals(bind) || method.getName().equals("onIconLoaded") || method.getName().equals("setIconState"))
                deoptimize.accept(method);
        }
    }
}
