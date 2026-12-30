package com.android.systemui.statusbar.notification.stack;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;

/** Minimal SystemUI surface for exercising the installed hooks without a ROM. */
public final class StackScrollAlgorithm {
    public static final class Ambient {
        public int scroll;
        public int getScrollY() { return scroll; }
    }

    public static final class State {
        public boolean inShelf;
    }

    public static final class Row extends View {
        public final State state = new State();
        public Row(Context context) { super(context); }
        public State getViewState() { return state; }
        public int getActualHeight() { return getHeight(); }
    }

    public static final class Stack extends FrameLayout {
        public final Ambient mAmbientState = new Ambient();
        public int mOwnScrollY, mStatusBarState, range = 400;
        public boolean mClearAllInProgress, mIsBeingDragged, animating;
        public View mDismissView;

        public Stack(Context context) { super(context); }
        public int getScrollRange() { return range; }
        public boolean isCurrentlyAnimating() { return animating; }
        public void clearNotifications(int mode, boolean a, boolean b, boolean c) {}

        @Override protected void dispatchDraw(Canvas canvas) { super.dispatchDraw(canvas); }
        @Override protected boolean drawChild(Canvas canvas, View child, long time) {
            return super.drawChild(canvas, child, time);
        }
    }

    public static final class Loader extends ClassLoader {
        @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
            return switch (name.substring(name.lastIndexOf('.') + 1)) {
                case "NotificationStackScrollLayout" -> Stack.class;
                case "ExpandableView", "ExpandableNotificationRow" -> Row.class;
                case "AmbientState" -> Ambient.class;
                case "ExpandableViewState" -> State.class;
                default -> super.loadClass(name);
            };
        }
    }
}
