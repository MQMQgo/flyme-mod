package io.github.mqmqgo.flymemod.lite;

import android.content.ComponentName;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class LauncherHiddenAppsHooks {
    private static final String POPUP = "com.android.launcher3.popup.PopupContainerWithArrow";
    private static final String CONTAINER = "com.meizu.flyme.view.SystemShortcutContainer";
    private final Consumer<Context> settings;
    private final BooleanSupplier menuEnabled;
    private final BiConsumer<String, Throwable> log;
    private final ThreadLocal<View> menuIcon = new ThreadLocal<>();
    LauncherHiddenAppsHooks(Consumer<Context> settings, BooleanSupplier menuEnabled,
            BiConsumer<String, Throwable> log) {
        this.settings = settings; this.menuEnabled = menuEnabled; this.log = log;
    }

    void install(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize)
            throws ReflectiveOperationException {
        Class<?> launcher = loader.loadClass("com.android.launcher3.Launcher");
        Class<?> item = loader.loadClass("com.android.launcher3.model.data.ItemInfo");
        Class<?> activityContextClass = loader.loadClass("com.android.launcher3.views.ActivityContext");
        Class<?> bubble = loader.loadClass("com.android.launcher3.BubbleTextView");
        Method component = item.getMethod("getTargetComponent");
        Field itemType = item.getField("itemType"), user = item.getField("user");
        Method getLauncher = launcher.getMethod("getLauncher", Context.class);
        Method closeAll = loader.loadClass("com.android.launcher3.AbstractFloatingView")
                .getMethod("closeAllOpenViews", activityContextClass);
        Method populate = loader.loadClass(POPUP).getDeclaredMethod("populateAndShowRowsFlyme", launcher, bubble, int.class);
        Class<?> containerClass = loader.loadClass(CONTAINER);
        Method shortcuts = containerClass.getDeclaredMethod("setShortcuts", LayoutInflater.class, List.class, boolean.class);
        Method inflateShortcuts = containerClass.getDeclaredMethod("inflate", LayoutInflater.class, int.class, List.class, boolean.class);

        installer.hook(POPUP, populate.getName(), chain -> {
            View icon = (View) chain.getArg(1);
            settings.accept(icon.getContext());
            Object info = icon.getTag();
            boolean eligible = info != null && item.isInstance(info) && itemType.getInt(info) == 0
                    && component.invoke(info) != null && android.os.Process.myUserHandle().equals(user.get(info));
            if (!eligible || !menuEnabled.getAsBoolean()) return chain.proceed();
            View previousIcon = menuIcon.get();
            menuIcon.set(icon);
            try { return chain.proceed(); }
            finally {
                if (previousIcon == null) menuIcon.remove(); else menuIcon.set(previousIcon);
            }
        }, launcher, bubble, int.class);

        installer.hook(CONTAINER, shortcuts.getName(), chain -> {
            Object result = chain.proceed();
            View icon = menuIcon.get();
            if (icon == null) return result;
            try {
                ViewGroup container = (ViewGroup) chain.getThisObject();
                Field normal = field(container.getClass(), "mNormalLayout");
                ViewGroup rows = (ViewGroup) normal.get(container);
                Context context = icon.getContext();
                int layout = context.getResources().getIdentifier("item_system_shortcut", "layout", context.getPackageName());
                if (layout == 0) throw new IllegalStateException("Missing Flyme item_system_shortcut");
                View row = ((LayoutInflater) chain.getArg(0)).inflate(layout, rows, false);
                TextView label = (TextView) row.getClass().getMethod("getTxtView").invoke(row);
                ImageView image = (ImageView) row.getClass().getMethod("getIcon").invoke(row);
                label.setText("隐藏");
                Drawable drawable = resolveShortcutIcon(context);
                if (drawable != null) {
                    image.setBackground(drawable.mutate());
                    image.setBackgroundTintList(ColorStateList.valueOf(label.getCurrentTextColor()));
                }
                row.setOnClickListener(v -> {
                    try {
                        settings.accept(context);
                        if (!menuEnabled.getAsBoolean()) return;
                        ComponentName target = (ComponentName) component.invoke(icon.getTag());
                        if (target == null) return;
                        Object launcherInstance = getLauncher.invoke(null, context);
                        closeAll.invoke(null, launcherInstance);
                        if (!PrivacySpaceStore.isPrivacyModeOn(context)) {
                            PrivacySpaceStore.openPrivacySpaceSettings(context);
                            return;
                        }
                        PrivacySpaceStore.addPackage(context, target.getPackageName());
                        Toast.makeText(context, "已隐藏，可在系统隐私空间管理", Toast.LENGTH_SHORT).show();
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        log.accept("Cannot hide launcher application", error);
                        Toast.makeText(context, "隐藏失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
                rows.addView(row);
                @SuppressWarnings("unchecked") List<View> views = (List<View>) field(container.getClass(), "mShortcutViews").get(container);
                views.add(row);
            } catch (ReflectiveOperationException | RuntimeException error) {
                log.accept("Cannot add Flyme hide shortcut", error);
            }
            return result;
        }, LayoutInflater.class, List.class, boolean.class);
        deoptimize.accept(populate); deoptimize.accept(shortcuts); deoptimize.accept(inflateShortcuts);
    }

    private static Drawable resolveShortcutIcon(Context context) {
        try { return LauncherIconEditor.flymeDrawable(context, "mc_ic_password_invisible"); }
        catch (RuntimeException ignored) { return null; }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field value = type.getDeclaredField(name); value.setAccessible(true); return value;
    }
}
