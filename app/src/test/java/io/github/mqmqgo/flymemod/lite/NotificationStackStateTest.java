package io.github.mqmqgo.flymemod.lite;

public final class NotificationStackStateTest {
    static class Base {
        private boolean gone;
        boolean hidden;
        float opacity = .8f;
        float getAlpha() { return opacity; }
    }
    static final class NativeState extends Base {
        int height = 90, clipBottomAmount = 8, clipTopAmount = 22;
        float scaleX = .97f, scaleY = 1, translationY = 530;
        boolean inShelf, hideSensitive = true;
        boolean shouldBeVisible = true;
        boolean getShouldBeVisible() { return shouldBeVisible; }
    }

    static final class LegacyState {
        private float mAlpha = .65f;
        private int height = 105;
    }

    public static void main(String[] args) throws Exception {
        var access = new NotificationStackState(NativeState.class);
        NativeState state = new NativeState();
        assert !access.visible(null);
        for (int pass = 0; pass < 500; pass++) {
            // Delayed native animation values must never be interpreted as a new preview scale.
            state.scaleX = state.scaleY = 1f - pass % 11 * .005f;
            float original = state.scaleX;
            state.hidden = pass % 3 == 0;
            state.inShelf = pass % 5 == 0;
            state.shouldBeVisible = pass % 7 != 0;
            assert access.visible(state) == (!state.hidden && !state.inShelf && state.shouldBeVisible);
            assert access.height(state) == 90;
            assert state.scaleX == original && state.scaleY == original && state.translationY == 530;
            assert state.getAlpha() == .8f && state.hideSensitive;
            assert state.clipBottomAmount == 8 && state.clipTopAmount == 22;
        }
        ((Base) state).gone = true;
        assert !access.visible(state);
        var legacy = new NotificationStackState(LegacyState.class);
        var row = new LegacyState();
        assert legacy.visible(row) && legacy.height(row) == 105;
        row.mAlpha = 0;
        assert !legacy.visible(row);
        System.out.println("PASS: read-only notification state, privacy, shelf and animated rows");
    }
}
