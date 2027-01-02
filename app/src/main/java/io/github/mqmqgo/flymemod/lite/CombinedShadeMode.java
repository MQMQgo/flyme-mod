package io.github.mqmqgo.flymemod.lite;

import java.lang.reflect.Method;

/** The notification panel can own QS animations only in Flyme's combined layout. */
final class CombinedShadeMode {
    private final Method classics, expansion, value;

    CombinedShadeMode(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> shade = loader.loadClass("com.android.systemui.shade.domain.interactor.ShadeInteractor");
        classics = shade.getMethod("isClassicsMode");
        expansion = shade.getMethod("isExpandToQsEnabled");
        value = loader.loadClass("kotlinx.coroutines.flow.StateFlow").getMethod("getValue");
    }

    boolean allowsExpansion(Object interactor) throws ReflectiveOperationException {
        // Availability of a second pull alone does not identify the selected layout.
        return interactor != null && enabled(classics, interactor) && enabled(expansion, interactor);
    }

    private boolean enabled(Method getter, Object interactor) throws ReflectiveOperationException {
        Object state = getter.invoke(interactor);
        return state != null && Boolean.TRUE.equals(value.invoke(state));
    }
}
