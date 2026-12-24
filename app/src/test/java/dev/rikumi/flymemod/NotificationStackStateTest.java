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
    public static void main(String[] args) throws Exception {
        var access = new NotificationStackState(NativeState.class);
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
        System.out.println("PASS: stack state restoration, privacy, clipping and 500 incremental resets");
    }
}
