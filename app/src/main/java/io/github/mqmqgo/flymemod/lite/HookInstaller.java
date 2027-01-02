package io.github.mqmqgo.flymemod.lite;

import io.github.libxposed.api.XposedInterface;

@FunctionalInterface
interface HookInstaller {
    void hook(String name, String method, XposedInterface.Hooker hooker, Class<?>... parameters);
}
