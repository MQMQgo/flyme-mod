package io.github.mqmqgo.flymemod.lite;

import android.content.Context;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** SystemUI owns Bluetooth state. Only filter the status-bar controller's visibility requests. */
final class StatusBarIconHooks {
    private static final String PHONE = "com.android.systemui.statusbar.phone.";
    private final Consumer<Context> loadSettings;
    private final BiConsumer<String, Throwable> log;
    private final Map<Object, Requests> controllers = new WeakHashMap<>();
    private EnumSet<StatusIcon> hidden = EnumSet.noneOf(StatusIcon.class);
    private String bluetoothSlot;
    private Method visibility, taggedVisibility;
    private Field context;

    private record Slot(String name, int tag) {}
    private static final class Requests {
        final Map<Slot, Boolean> requested = new HashMap<>();
        boolean applying;
    }

    StatusBarIconHooks(Consumer<Context> loadSettings, BiConsumer<String, Throwable> log) {
        this.loadSettings = loadSettings;
        this.log = log;
    }

    void install(ClassLoader loader, BiConsumer<Executable, XposedInterface.Hooker> hook,
                 Consumer<Method> deoptimize) throws ReflectiveOperationException {
        Class<?> type;
        try { type = loader.loadClass(PHONE + "ui.StatusBarIconControllerImpl"); }
        catch (ClassNotFoundException ignored) { type = loader.loadClass(PHONE + "StatusBarIconControllerImpl"); }
        context = optionalField(type, "mContext");

        Method[] methods = type.getDeclaredMethods();
        for (Method method : methods) {
            if (!method.getName().equals("setIconVisibility") || Modifier.isStatic(method.getModifiers())) continue;
            Class<?>[] p = method.getParameterTypes();
            if (p.length < 2 || p[0] != String.class || p[1] != boolean.class) continue;
            if (p.length == 2) visibility = method;
            else if (p.length == 3 && p[2] == int.class) taggedVisibility = method;
            else continue;
            method.setAccessible(true);
            hook.accept(method, this::onVisibility);
            deoptimize.accept(method);
        }
        if (visibility == null && taggedVisibility == null)
            throw new NoSuchMethodException(type.getName() + ".setIconVisibility");

        // Replacing a Bluetooth drawable can create a visible holder without a visibility call.
        for (Method method : methods) {
            if (!method.getName().equals("setIcon") || Modifier.isStatic(method.getModifiers())) continue;
            Class<?>[] p = method.getParameterTypes();
            for (int i = 0; i < p.length; i++) {
                if (p[i] != String.class) continue;
                int index = i;
                hook.accept(method, chain -> {
                    Object result = chain.proceed();
                    if (chain.getArg(index) instanceof String slot) iconChanged(chain.getThisObject(), slot);
                    return result;
                });
                deoptimize.accept(method);
                break;
            }
        }
        try {
            Class<?> policy = loader.loadClass(PHONE + "PhoneStatusBarPolicy");
            Field slot = optionalField(policy, "mSlotBluetooth");
            if (slot == null) return;
            for (var constructor : policy.getDeclaredConstructors()) {
                hook.accept(constructor, chain -> {
                    Object result = chain.proceed();
                    try {
                        if (slot.get(chain.getThisObject()) instanceof String name && !name.isEmpty()
                                && !name.equals(bluetoothSlot)) update(hidden, name);
                    } catch (IllegalAccessException error) {
                        log.accept("Cannot read Bluetooth slot", error);
                    }
                    return result;
                });
            }
        } catch (ClassNotFoundException ignored) {
            // The standard Bluetooth slot works independently of the policy class.
        }
    }

    private static Field optionalField(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {}
        }
        return null;
    }

    private Requests requests(Object controller) {
        Requests state = controllers.get(controller);
        if (state == null) {
            state = new Requests();
            controllers.put(controller, state);
            if (context != null) {
                try {
                    if (context.get(controller) instanceof Context ctx) loadSettings.accept(ctx);
                } catch (IllegalAccessException ignored) {}
            }
        }
        return state;
    }

    private Object onVisibility(XposedInterface.Chain chain) throws Throwable {
        if (!(chain.getArg(0) instanceof String name)) return chain.proceed();
        Requests state = requests(chain.getThisObject());
        if (state.applying) return chain.proceed();
        boolean requested = (boolean) chain.getArg(1);
        boolean tagged = chain.getArgs().size() == 3;
        int tag = tagged ? (int) chain.getArg(2) : 0;
        state.requested.put(new Slot(name, tag), requested);
        if (!requested || !hidden.contains(StatusIcon.forSlot(name, bluetoothSlot))) return chain.proceed();
        // The two-argument setter can delegate to the tagged one. Never save our
        // forced false as SystemUI's latest request.
        state.applying = true;
        try {
            return chain.proceed(tagged ? new Object[]{name, false, tag} : new Object[]{name, false});
        } finally {
            state.applying = false;
        }
    }

    private void iconChanged(Object controller, String name) {
        StatusIcon icon = StatusIcon.forSlot(name, bluetoothSlot);
        boolean unresolved = icon == null && bluetoothSlot == null;
        if (icon != StatusIcon.BLUETOOTH && !unresolved) return;
        Requests state = requests(controller);
        if (state.applying) return;
        Slot slot = new Slot(name, 0);
        // A policy constructor may set its icon before we can read mSlotBluetooth.
        state.requested.putIfAbsent(slot, true);
        if (icon == StatusIcon.BLUETOOTH && hidden.contains(icon)) apply(controller, state, slot, false);
    }

    void configure(SettingsSnapshot snapshot) {
        EnumSet<StatusIcon> next = EnumSet.noneOf(StatusIcon.class);
        for (StatusIcon icon : StatusIcon.values()) if (snapshot.enabled(icon.key)) next.add(icon);
        if (!hidden.equals(next)) update(next, bluetoothSlot);
    }

    private void update(EnumSet<StatusIcon> next, String slotName) {
        var previous = hidden;
        String oldName = bluetoothSlot;
        hidden = next;
        bluetoothSlot = slotName;
        controllers.forEach((controller, state) -> state.requested.forEach((slot, requested) -> {
            boolean before = previous.contains(StatusIcon.forSlot(slot.name, oldName));
            boolean after = next.contains(StatusIcon.forSlot(slot.name, slotName));
            // Recreating the holder can show it even after a system request to hide it.
            if (before != after) apply(controller, state, slot, requested && !after);
        }));
    }

    private void apply(Object controller, Requests state, Slot slot, boolean visible) {
        state.applying = true;
        try {
            if (slot.tag == 0 && visibility != null) visibility.invoke(controller, slot.name, visible);
            else taggedVisibility.invoke(controller, slot.name, visible, slot.tag);
        } catch (ReflectiveOperationException | RuntimeException error) {
            log.accept("Cannot refresh status icon " + slot.name, error);
        } finally {
            state.applying = false;
        }
    }
}
