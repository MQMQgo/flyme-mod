package android.view;

import java.util.ArrayDeque;

public final class View {
    public boolean attached = true;
    public final ArrayDeque<Runnable> frames = new ArrayDeque<>();
    public boolean isAttachedToWindow() { return attached; }
    public void postOnAnimation(Runnable frame) { frames.add(frame); }
    public boolean removeCallbacks(Runnable frame) { return frames.remove(frame); }
}
