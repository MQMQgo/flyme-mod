package io.github.mqmqgo.flymemod.lite;

public final class CombinedShadeModeTest {
    public static final class Flow {
        Boolean current;
        public Boolean getValue() { return current; }
    }

    public static final class Shade {
        final Flow classics = new Flow();
        final Flow expansion = new Flow();
        public Flow isClassicsMode() { return classics; }
        public Flow isExpandToQsEnabled() { return expansion; }
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        CombinedShadeMode mode = new CombinedShadeMode(new ClassLoader() {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "com.android.systemui.shade.domain.interactor.ShadeInteractor" -> Shade.class;
                    case "kotlinx.coroutines.flow.StateFlow" -> Flow.class;
                    default -> super.loadClass(name);
                };
            }
        });
        Shade shade = new Shade();
        assert !mode.allowsExpansion(null);
        assert !mode.allowsExpansion(shade);
        shade.classics.current = false;
        for (boolean quickSettingsAvailable : new boolean[]{false, true, false}) {
            shade.expansion.current = quickSettingsAvailable;
            assert !mode.allowsExpansion(shade) : "separate notification panel must stay native";
        }
        shade.classics.current = true;
        assert !mode.allowsExpansion(shade);
        shade.expansion.current = true;
        assert mode.allowsExpansion(shade);
        shade.classics.current = false;
        assert !mode.allowsExpansion(shade) : "layout switch must take effect immediately";
        System.out.println("PASS: separate and combined notification shade ownership");
    }
}
