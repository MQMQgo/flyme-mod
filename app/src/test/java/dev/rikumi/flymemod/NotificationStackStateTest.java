package dev.rikumi.flymemod;

public final class NotificationStackStateTest {
    static class Base {
        private boolean gone;
        float mYTranslation = 530, zTranslation = 4, scaleX = .97f, scaleY = 1;
        boolean hidden;
        private float opacity = .8f;
        float getAlpha() { return opacity; }
        void setAlpha(float value) { opacity = value; }
    }
    static final class NativeState extends Base {
        int height = 90, clipBottomAmount = 8, clipTopAmount = 22;
        boolean inShelf, hideSensitive = true;
    }
    private static void resetFromRenderedView(NotificationStackState access) throws Exception {
        var tracker = access.new PreviewScales();
        var state = new NativeState();
        var row = new NotificationStackState.Card();
        state.scaleX = state.scaleY = 1;
        float viewScale = 1;
        for (int pass = 0; pass < 200; pass++) {
            access.restore(row);
            // SystemUI seeds the next model with scale read from the last displayed view.
            state.scaleX = state.scaleY = viewScale;
            tracker.afterReset();
            assert state.scaleX == 1 && state.scaleY == 1;
            assert access.read(row, state, true);
            row.y = 530;
            row.displayHeight = state.height;
            row.opacity = .8f;
            row.previewClip = 65;
            row.scale = pass % 2 == 0 ? .95f : .90f;
            access.apply(row, 0);
            tracker.remember(row);
            assert state.scaleX == row.scale && state.scaleY == row.scale;
            assert state.clipTopAmount == 65 && state.hideSensitive;
            viewScale = state.scaleX;
        }
        access.restore(row);
        for (float scale : new float[]{.9f, .946f, .98f, 1f}) {
            state.scaleX = state.scaleY = scale;
            tracker.afterReset();
            assert state.scaleX == 1 && state.scaleY == 1;
        }
        state.scaleX = .97f;
        tracker.afterReset();
        assert state.scaleX == .97f && state.scaleY == 1f;
        assert state.clipTopAmount == 22 && state.clipBottomAmount == 8;
        assert access.read(row, state, true);
        access.clipAtButton(row, 590);
        assert state.clipBottomAmount == 30;
        access.restore(row);
        assert state.clipBottomAmount == 8;
    }

    public static void main(String[] args) throws Exception {
        var access = new NotificationStackState(NativeState.class);
        resetFromRenderedView(access);
        var row = new NotificationStackState.Card();
        NativeState original = new NativeState();
        original.hidden = true;
        assert !access.read(row, original, false);
        original.inShelf = true;
        assert !access.read(row, original, true); // lockscreen visibility wins over overflow
        assert access.read(row, original, false);
        assert row.alpha == 0;
        row.y = 420;
        row.opacity = .64f;
        row.scale = .95f;
        row.elevation = 6;
        row.displayHeight = 72;
        for (int i = 0; i < 500; i++) {
            access.apply(row, 0);
            assert !original.hidden && !original.inShelf && original.hideSensitive;
            assert original.height == 72 && original.clipBottomAmount == 0 && original.clipTopAmount == 0;
            assert original.scaleX == .97f * .95f && original.scaleY == .95f;
            assert original.mYTranslation == 420 && original.zTranslation == 10;
            assert original.getAlpha() == .64f;
            access.restore(row);
            assert original.height == 90 && original.clipBottomAmount == 8 && original.clipTopAmount == 22;
            assert original.hidden && original.inShelf && original.hideSensitive;
            assert original.getAlpha() == .8f && original.scaleX == .97f && original.scaleY == 1f;
            assert original.mYTranslation == 530 && original.zTranslation == 4;
        }
        original.hidden = original.inShelf = false;
        assert access.read(row, original, true);
        row.opacity = 0;
        access.apply(row, 0);
        assert original.hidden && original.getAlpha() == 0;
        access.restore(row);
        assert !original.hidden && original.getAlpha() == .8f;
        ((Base) original).gone = true;
        assert !access.read(row, original, false);
        System.out.println("PASS: preview scale feedback, privacy, clear button and 500 incremental resets");
    }
}
