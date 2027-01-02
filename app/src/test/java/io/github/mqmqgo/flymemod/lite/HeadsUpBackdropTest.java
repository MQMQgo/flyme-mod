package io.github.mqmqgo.flymemod.lite;

import android.app.Activity;
import android.app.Application;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, application = Application.class, manifest = Config.NONE)
public final class HeadsUpBackdropTest {
    private final HeadsUpBackdrop popup = new HeadsUpBackdrop();
    private FrameLayout row;
    private View card;
    private final int[] origin = new int[2];

    @Before public void setUp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout stack = new FrameLayout(activity);
        activity.setContentView(stack);
        stack.layout(0, 0, 550, 1200);
        row = new FrameLayout(activity);
        stack.addView(row);
        row.layout(28, 52, 520, 254);
        card = new View(activity);
        row.addView(card);
        card.layout(0, 0, 492, 144);
        stack.getLocationInWindow(origin);
    }

    @Test public void collapsedListCanStillHaveAnIndependentWindowCard() {
        popup.measure(row, 0, 0, 0, 34, card, null, 255, null, true);
        assertTrue(popup.mapToWindow(row, new Matrix(), new RectF(popup.clip)));
        Rect expected = new Rect(28, 52, 520, 196);
        expected.offset(origin[0], origin[1]);
        assertEquals(expected, popup.window.bounds);
        assertEquals(new RectF(expected), popup.window.clip);
        assertEquals(34f, popup.window.radius, 0f);
        popup.measure(row, 0, 0, 0, 34, card, null, 255, null, false);
        assertTrue(popup.bounds.isEmpty());
    }

    @Test public void childAndRowTransformsAreAppliedOnceAndClipsStayInWindowSpace() {
        row.setPivotX(0);
        row.setPivotY(0);
        row.setScaleX(.5f);
        row.setScaleY(.5f);
        row.setTranslationY(-8);
        ((View) row.getParent()).scrollTo(0, 4);
        card.setTranslationY(12);
        card.setAlpha(.5f);
        popup.measure(row, 144, 20, 4, 34, card, new Rect(4, 0, 488, 120), 255, null, true);
        Matrix transform = new Matrix(row.getMatrix());
        transform.postTranslate(28, 48);
        assertTrue(popup.mapToWindow(row, transform, new RectF(popup.clip)));
        Rect expected = new Rect(30, 46, 272, 106);
        expected.offset(origin[0], origin[1]);
        assertEquals(expected, popup.window.bounds);
        expected.top += 4;
        assertEquals(new RectF(expected), popup.window.clip);
        assertEquals(17f, popup.window.radius, .001f);
        assertEquals(.5f, popup.alpha, .001f);
    }

    @Test public void invalidGeometryMustNotReplaceTheNativeCard() {
        popup.measure(row, 144, 0, 0, 34, card, null, 255, null, true);
        assertFalse(popup.mapToWindow(row, new Matrix(), new RectF(0, 160, 492, 201)));
        Matrix rotated = new Matrix();
        rotated.setRotate(15f);
        assertFalse(popup.mapToWindow(row, rotated, new RectF(popup.clip)));
        Matrix hidden = new Matrix();
        hidden.setScale(0f, 1f);
        assertFalse(popup.mapToWindow(row, hidden, new RectF(popup.clip)));
    }
}
