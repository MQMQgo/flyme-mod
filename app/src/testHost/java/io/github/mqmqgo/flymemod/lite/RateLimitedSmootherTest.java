package io.github.mqmqgo.flymemod.lite;

import android.os.SystemClock;
import android.view.View;

public final class RateLimitedSmootherTest {
    public static void main(String[] args) {
        View center = new View();
        RateLimitedSmoother height = new RateLimitedSmoother(0.5f);
        int[] writes = {0};
        Runnable write = () -> writes[0]++;
        height.snap(center, 1000f);
        height.update(center, 0f, 600f, write);
        height.update(center, 250f, 600f, write);
        assert center.frames.size() == 1 && height.isSettling();

        // SystemUI can abort a close without setting another height. It must regain
        // ownership immediately, even if Choreographer already collected this frame.
        Runnable oldClose = center.frames.remove();
        height.cancel(center);
        assert !height.isSettling() : "cancelled close still owns the gesture";
        assert height.current() == height.target() : "fling end would flush an obsolete target";
        oldClose.run();
        assert center.frames.isEmpty() && writes[0] == 0;

        height.update(center, 300f, 600f, write);
        SystemClock.advance(16);
        oldClose.run();
        assert center.frames.size() == 1 && writes[0] == 0 : "old close advanced a new gesture";
        center.frames.remove().run();
        assert writes[0] == 1 && height.isSettling();
        height.snap(center, 1000f);
        assert center.frames.isEmpty() && !height.isSettling();

        // Hand-off to a replacement host invalidates even a dequeued callback.
        height.update(center, 0f, 600f, write);
        Runnable beforeHandoff = center.frames.remove();
        View next = new View();
        float[] rendered = {-1f};
        height.update(next, 700f, 600f, () -> rendered[0] = height.current());
        beforeHandoff.run();
        assert next.frames.size() == 1 && rendered[0] == -1f;
        for (int i = 0; i < 100 && !next.frames.isEmpty(); i++) {
            SystemClock.advance(16);
            next.frames.remove().run();
        }
        assert rendered[0] == 700f : "missing final render";
        assert !height.isSettling() && next.frames.isEmpty();

        height.update(next, 0f, 600f, write);
        next.attached = false;
        next.frames.remove().run();
        assert !height.isSettling() && writes[0] == 1;
        assert height.update(next, 500f, 600f, write) == 500f;
        assert !height.isSettling() && next.frames.isEmpty();
        System.out.println("PASS: interrupted shade transitions and final frame delivery");
    }
}
