package io.github.mqmqgo.flymemod.lite;

public final class HeadsUpSignalsTest {
    private static class NativeBase {
        private boolean mIsHeadsUpStatus, mIsHeadsUpAnimation;
        private boolean isHeadsUpState() { return mIsHeadsUpStatus; }
    }

    private static final class Layout {
        boolean mIsHeadsUp;
        int mHeadsUpHeight = 142;
    }

    private static final class Row extends NativeBase {
        final Layout layout = new Layout();
        boolean pinned, leaving, starting, pulsing, staying, locked;
        boolean isPinned() { return pinned; }
        boolean isHeadsUpAnimatingAway() { return leaving; }
        boolean isHeadsUp() { return starting; }
        boolean showingPulsing() { return pulsing; }
        boolean isOnKeyguard() { return locked; }
        boolean mustStayOnScreen() { return staying; }
        Layout getShowingLayout() { return layout; }
    }

    private static final class Alternative {
        boolean showing;
        private boolean isHeadsUpState() { return showing; }
        boolean isPinned() { throw new IllegalStateException("entry not bound yet"); }
    }

    public static void main(String[] args) {
        HeadsUpSignals signals = new HeadsUpSignals(Row.class);
        Row row = new Row();
        NativeBase base = row;
        for (int mask = 0; mask < 256; mask++) {
            row.pinned = (mask & 1) != 0;
            row.leaving = (mask & 2) != 0;
            row.starting = (mask & 4) != 0;
            row.staying = (mask & 8) != 0;
            base.mIsHeadsUpStatus = (mask & 16) != 0;
            base.mIsHeadsUpAnimation = (mask & 32) != 0;
            row.layout.mIsHeadsUp = (mask & 64) != 0;
            boolean separate = (mask & 128) != 0;
            assert signals.standalone(row, separate) == (row.pinned || row.leaving || row.layout.mIsHeadsUp
                    || separate && (base.mIsHeadsUpStatus || row.starting));
            row.locked = true;
            assert !signals.standalone(row, separate);
            row.locked = false;
            assert signals.pinnedOrLeaving(row) == ((mask & 3) != 0);
            assert signals.contentHeight(signals.showingHeadsUp(row)) == (row.layout.mIsHeadsUp ? 142 : 0);
            for (int bar = -1; bar <= 2; bar++) {
                assert !signals.floating(row, true, bar, separate);
                row.pulsing = true;
                assert !signals.floating(row, false, bar, separate);
                row.pulsing = false;
                boolean expected = bar == 0 ? mask != 0 : bar < 0 && (mask & 3) != 0;
                assert signals.floating(row, false, bar, separate) == expected : mask;
            }
        }
        var other = new Alternative();
        var compatible = new HeadsUpSignals(Alternative.class);
        assert !compatible.floating(other, false, 0, false);
        other.showing = true;
        assert compatible.floating(other, false, 0, false);
        assert !compatible.floating(other, false, 1, true);
        assert compatible.showingHeadsUp(other) == null;
        System.out.println("PASS: heads-up state, private Flyme fields, template height and lock-screen isolation");
    }
}
