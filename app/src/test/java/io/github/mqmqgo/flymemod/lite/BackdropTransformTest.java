package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, manifest = Config.NONE, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BackdropTransformTest {
    @Test public void unpaddedWrapperDoesNotBlankReturningShadeButRealClipsStillApply() {
        var transform = new BackdropTransform();
        var wrapper = new FrameLayout(RuntimeEnvironment.getApplication());
        wrapper.setClipChildren(false);
        wrapper.setClipToPadding(true);
        wrapper.layout(0, 0, 300, 0);
        var full = new RectF(0, 0, 300, 160);
        var area = new RectF(full);
        transform.clipGroup(area, wrapper, false);
        assertEquals(full, area);
        transform.clipGroup(area, wrapper, true);
        assertTrue(area.isEmpty());
        area.set(full);
        wrapper.setClipChildren(true);
        transform.clipGroup(area, wrapper, false);
        assertTrue(area.isEmpty());

        wrapper.layout(0, 0, 300, 100);
        wrapper.setPadding(4, 9, 3, 12);
        wrapper.setClipChildren(false);
        area.set(full);
        transform.clipGroup(area, wrapper, false);
        assertEquals(new RectF(4, 9, 297, 88), area);
        wrapper.setClipToPadding(false);
        area.set(full);
        transform.clipGroup(area, wrapper, false);
        assertEquals(full, area);
        wrapper.setClipChildren(true);
        transform.clipGroup(area, wrapper, false);
        assertEquals(new RectF(0, 0, 300, 100), area);
    }

    @Test public void translationThenScaleAndRotationMatchFullInverseWithoutChangingClipOrRadii() {
        var tx = new BackdropTransform();
        var full = new Matrix();
        var child = new Matrix();
        for (int step = 0; step < 8; ++step) {
            child.reset();
            if (step == 2 || step == 5) child.setTranslate(-3.75f, 4.25f);
            if (step == 4) child.setScale(.89f, .82f, 55, 60);
            if (step == 6) child.setRotate(23, 12, 16);
            if (step == 7) child.setValues(new float[] {1,0,15, 0,1,-3, .0002f,0,1});
            int dx = 7 - step, dy = -4 + step;
            assertTrue(tx.advance(child, dx, dy));
            full.postConcat(child);
            full.postTranslate(dx, dy);
            var back = new Matrix();
            assertTrue(full.invert(back));
            var a = new RectF(-5, 15, 177, 370);
            var b = new RectF(a);
            tx.toLocal(a);
            back.mapRect(b);
            assertRect(b, a);
            var clip = new RectF(0, 0, 158, 600);
            tx.intersect(clip, -5, 15, 177, 370);
            assertTrue(b.intersect(0, 0, 158, 600));
            assertRect(b, clip);
            float[] vectors = {10, 0, 0, 20};
            var expected = vectors.clone();
            back.mapVectors(expected);
            tx.localVectors(vectors);
            assertArrayEquals(expected, vectors, .001f);
            assertEquals(full, tx.toAncestor());
        }
    }

    @Test public void singularOrEmptyClipDoesNotLeavePixelsBehindAndNextTraversalStartsFresh() {
        var tx = new BackdropTransform();
        var m = new Matrix();
        m.setScale(0, 1);
        assertFalse(tx.advance(m, 3, 9));
        tx.reset();
        assertTrue(tx.toAncestor().isIdentity());
        m.setTranslate(7.5f, 0);
        assertTrue(tx.advance(m, 4, 12));
        var visible = new RectF(0, 0, 100, 100);
        tx.intersect(visible, 12, 30, 90, 58);
        assertEquals(new RectF(.5f, 18, 78.5f, 46), visible);
        tx.intersect(visible, 50, 30, 50, 35);
        assertTrue(visible.isEmpty());
        tx.reset();
        assertTrue(tx.toAncestor().isIdentity());
    }

    private static void assertRect(RectF a, RectF b) {
        assertEquals(a.left, b.left, .001f);
        assertEquals(a.top, b.top, .001f);
        assertEquals(a.right, b.right, .001f);
        assertEquals(a.bottom, b.bottom, .001f);
    }
}
