package io.github.mqmqgo.flymemod.lite;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;

public final class NotificationStackLayersTest {
    public static void main(String[] args) throws InterruptedException, ExecutionException {
        var stack = new NotificationStackLayers();
        var other = new NotificationStackLayers();
        Object front = new Object(), third = new Object(), fourth = new Object();
        // Bind separately composited materials before the host records its display list.
        var a = stack.layer(front);
        var b = stack.layer(third);
        var c = stack.layer(fourth);
        assert stack.layer(fourth) == c;
        assert stack.matches(fourth, c) && !stack.matches(third, c);
        stack.begin();
        stack.fold(third);
        stack.begin(); // last scan stopped after finding an interacting row
        assert !stack.folded(front) && !stack.folded(fourth);
        var render = Executors.newSingleThreadExecutor();
        try {
            for (int i = 0; i < 100; i++) {
                stack.fold(fourth);
                assert !c.folded();
                stack.publish();
                assert stack.folded(fourth) && !stack.folded(third);
                assert !other.folded(fourth);
                assert render.submit(() -> !a.folded() && !b.folded() && c.folded()).get();
                for (float alpha : new float[]{.15f, .53f, 1f, .31f, 0f}) {
                    stack.reveal(alpha);
                    assert stack.behind(fourth) && !stack.behind(front);
                    assert render.submit(() -> a.opacity() == 1 && b.opacity() == 1
                            && c.opacity() == alpha && c.folded() == (alpha == 0)).get();
                }
                // A new notification changes the folded rows and a row is rebound at the front.
                stack.fold(third);
                assert !b.folded() && c.folded();
                stack.publish();
                assert !stack.folded(fourth) && stack.folded(third);
                assert render.submit(() -> !a.folded() && b.folded() && !c.folded()).get();
                // A cancelled preview or an active scroll releases all materials together.
                stack.fold(front);
                stack.clear();
                stack.publish();
                assert render.submit(() -> !a.folded() && !b.folded() && !c.folded()).get();
            }
        } finally {
            render.shutdownNow();
        }
        System.out.println("PASS: coordinated notification and glass visibility, reorder, cancel and scroll");
    }
}
