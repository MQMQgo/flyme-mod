package io.github.mqmqgo.flymemod.lite;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;
import com.android.systemui.statusbar.notification.stack.StackScrollAlgorithm.*;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, manifest = Config.NONE, application = Application.class, qualifiers = "mdpi")
public class NotificationStackHooksTest {
    private final Map<String, XposedInterface.Hooker> hooks = new HashMap<>();
    private final Row[] rows = new Row[6];
    private Stack stack;
    private NotificationStackHooks controller;
    private Canvas canvas;
    private int drawn, clearCalls;

    private final class Call implements XposedInterface.Chain {
        final String name;
        final Object[] args;
        Call(String name, Object... args) { this.name = name; this.args = args; }
        Object run() throws Throwable { return hooks.get(name).intercept(this); }
        public Object getThisObject() { return stack; }
        public Object getArg(int i) { return args[i]; }
        public List<Object> getArgs() { return Arrays.asList(args); }
        public Executable getExecutable() { throw new AssertionError(); }
        public Object proceedWith(Object self) { throw new AssertionError(); }
        public Object proceedWith(Object self, Object[] other) { throw new AssertionError(); }
        public Object proceed(Object[] other) { throw new AssertionError(); }
        public Object proceed() throws Throwable {
            switch (name) {
                case "dispatchDraw" -> {
                    for (Row row : rows) {
                        if (row.getParent() == stack && row.getVisibility() == View.VISIBLE)
                            new Call("drawChild", canvas, row, 0L).run();
                    }
                }
                case "drawChild" -> drawn++;
                case "clearNotifications" -> {
                    clearCalls++;
                    stack.mDismissView.setVisibility(View.INVISIBLE);
                    stack.range = 0;
                }
                default -> throw new AssertionError(name);
            }
            return false;
        }
    }

    @Before public void setup() throws Throwable {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        stack = new Stack(activity);
        host.addView(stack);
        host.addView(stack.mDismissView = new View(activity));
        host.layout(0, 0, 360, 540);
        stack.layout(0, 0, 360, 540);
        stack.mDismissView.layout(160, 440, 200, 480);
        for (int i = 0; i < rows.length; i++) {
            Row row = rows[i] = new Row(activity);
            stack.addView(row);
            row.layout(10, 0, 350, 100);
        }
        canvas = new Canvas(Bitmap.createBitmap(360, 540, Bitmap.Config.ARGB_8888));
        controller = new NotificationStackHooks(new Loader(), c -> {}, () -> false,
                (message, error) -> { throw new AssertionError(message, error); });
        controller.install((owner, name, hook, types) -> hooks.put(name, hook), method -> {});
        var snapshot = new SettingsSnapshot(new String[]{ModuleSettings.NOTIFICATION_STACK}, i -> 1);
        controller.configure(snapshot, NotificationFill.from(snapshot));
        scroll(0);
    }

    private void scroll(int y) {
        stack.mOwnScrollY = stack.mAmbientState.scroll = y;
        for (int i = 0; i < rows.length; i++) rows[i].setY(80 + 110 * i - y);
    }

    private void frame(int ms) throws Throwable {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ms));
        drawn = 0;
        int count = canvas.getSaveCount();
        new Call("dispatchDraw", canvas).run();
        assertEquals(count, canvas.getSaveCount());
    }

    private float glass(int i) { return controller.layerFor(stack, rows[i]).opacity(); }

    @Test public void shelfExitAndPressDoNotRevealOneFrameOfTheFullList() throws Throwable {
        for (int i = 4; i <= 5; i++) {
            rows[i].state.inShelf = true;
            rows[i].setVisibility(View.INVISIBLE);
        }
        frame(0);
        assertEquals(3, drawn);
        assertEquals(0, glass(4), 0);
        stack.mIsBeingDragged = true;
        for (int i = 4; i <= 5; i++) {
            rows[i].state.inShelf = false;
            rows[i].setVisibility(View.VISIBLE);
        }
        rows[2].setScaleX(.97f);
        stack.range = 0;
        stack.mDismissView.setVisibility(View.INVISIBLE);
        scroll(6);
        stack.mOwnScrollY = 210;
        frame(8);
        assertEquals(3, drawn);
        assertEquals(0, glass(3), 0);
        assertEquals(.97f, rows[2].getScaleX(), 0);
        float prev = 0;
        for (int y = 8; y <= 100; y += 2) {
            scroll(y);
            if (y % 4 == 0) stack.mAmbientState.scroll = 0;
            frame(8);
            assertEquals(glass(3), glass(4), 0);
            assertTrue(glass(3) >= prev && glass(3) - prev < .06f);
            prev = glass(3);
        }
        assertEquals(1, prev, 0);
        assertEquals(6, drawn);
    }

    @Test public void delayedClearFlagAndRemovalKeepMaskUntilTheSurvivorIsReady() throws Throwable {
        frame(0);
        new Call("clearNotifications", 0, true, true, false).run();
        assertEquals(1, clearCalls);
        frame(16);
        assertEquals(3, drawn);
        stack.mClearAllInProgress = true;
        stack.removeView(rows[2]);
        frame(32);
        assertEquals(2, drawn);
        assertEquals(0, glass(3), 0);
        stack.animating = true;
        stack.mClearAllInProgress = false;
        for (Row row : rows) if (row != rows[3]) stack.removeView(row);
        rows[3].setY(80);
        frame(150);
        assertEquals(0, glass(3), 0);
        stack.animating = false;
        frame(16);
        frame(64);
        assertEquals(1, glass(3), 0);
        assertEquals(1, drawn);
    }

    @Test public void decorChangesAndFingerHoldKeepTheSamePartialStack() throws Throwable {
        frame(0);
        stack.mIsBeingDragged = true;
        scroll(36);
        for (int i = 0; i < 6; i++) frame(16);
        float partial = glass(3);
        assertTrue(partial > 0 && partial < 1);
        View header = new View(stack.getContext());
        stack.addView(header, 0);
        frame(200);
        assertEquals(partial, glass(3), 0);
        stack.removeView(header);
        frame(200);
        assertEquals(partial, glass(3), 0);
        stack.mIsBeingDragged = false;
        for (int i = 0; i < 15; i++) frame(16);
        assertEquals(1, glass(3), 0);
    }

    @Test public void flingAndReturnUseTheSameCapWithoutSlowingNativeScroll() throws Throwable {
        for (int status : new int[]{0, 1}) {
            stack.mStatusBarState = status;
            frame(0);
            scroll(220);
            for (int i = 1; i <= 11; i++) {
                frame(16);
                assertEquals(Math.min(1, i * .1f), glass(3), .001f);
                assertEquals(220, stack.mOwnScrollY);
                assertEquals(80, rows[2].getY(), 0);
            }
            scroll(0);
            for (int i = 1; i <= 11; i++) {
                frame(16);
                assertEquals(Math.max(0, 1 - i * .1f), glass(3), .001f);
                assertEquals(0, stack.mOwnScrollY);
                assertEquals(300, rows[2].getY(), 0);
            }
            assertEquals(3, drawn);
        }
    }

    @Test public void liveSpeedChangeDoesNotRestartOrFold() throws Throwable {
        frame(0);
        scroll(200);
        frame(16);
        assertEquals(.1f, glass(3), .001f);
        String[] keys = {ModuleSettings.NOTIFICATION_STACK, ModuleSettings.NOTIFICATION_STACK_LIMIT,
                ModuleSettings.NOTIFICATION_STACK_SPEED};
        var slow = new SettingsSnapshot(keys, i -> i == 2 ? 50 : 1);
        controller.configure(slow, NotificationFill.from(slow));
        frame(16);
        assertEquals(.15f, glass(3), .001f);
        scroll(0);
        frame(16);
        assertEquals(.1f, glass(3), .001f);
        var off = new SettingsSnapshot(keys, i -> i == 1 ? 0 : 1);
        controller.configure(off, NotificationFill.from(off));
        scroll(200);
        frame(8);
        assertEquals(1, glass(3), 0);
    }

    @Test public void stackSpeedSwitchRetainsTheLimitAcrossBackup() throws Exception {
        var context = stack.getContext();
        var prefs = ModuleSettings.preferences(context);
        var provider = Robolectric.buildContentProvider(SettingsProvider.class)
                .create(ModuleSettings.URI.getAuthority()).get();
        for (int raw : new int[]{0, 130, 300}) {
            prefs.edit().putInt(ModuleSettings.NOTIFICATION_STACK_SPEED, raw)
                    .putBoolean(ModuleSettings.NOTIFICATION_STACK_LIMIT, false).commit();
            var backup = SettingsBackup.INSTANCE;
            var bytes = backup.encode(context).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            prefs.edit().clear().commit();
            backup.restore(context, backup.decode(new java.io.ByteArrayInputStream(bytes)));
            try (var cursor = provider.query(ModuleSettings.URI, null, null, null, null)) {
                assertTrue(cursor.moveToFirst());
                var snapshot = new SettingsSnapshot(cursor.getColumnNames(), cursor::getInt);
                assertFalse(snapshot.enabled(ModuleSettings.NOTIFICATION_STACK_LIMIT, true));
                assertEquals(NotificationStackMotion.clampSpeed(raw),
                        snapshot.get(ModuleSettings.NOTIFICATION_STACK_SPEED, -1));
            }
        }
    }

    @Test public void clearingPartwayThroughLockscreenGestureNeverRunsTheIdleReveal() throws Throwable {
        stack.mStatusBarState = 1;
        frame(0);
        scroll(36);
        frame(8);
        float partial = glass(3);
        assertTrue(partial > 0 && partial < 1);
        stack.mClearAllInProgress = true;
        scroll(0);
        for (int i = 0; i < 30; i++) {
            frame(16);
            assertEquals(partial, glass(3), 0);
        }
        stack.mClearAllInProgress = false;
        frame(16);
        frame(64);
        assertEquals(0, glass(3), 0);
        assertEquals(3, drawn);
    }

    @Test public void noOpClearDoesNotBlinkAndUnrelatedAnimationCannotKeepTheMask() {
        var clear = new NotificationStackClear();
        clear.begin(0);
        for (int t = 0; t < 120; t += 8) {
            assertTrue(clear.hold(false, false, t));
            assertEquals(1f, clear.edgeAlpha(t), 0);
        }
        assertFalse(clear.hold(false, false, 120));
        float previous = 1;
        for (int t = 200; t <= 450; t += 10) {
            assertTrue(clear.hold(true, false, t));
            assertTrue(clear.edgeAlpha(t) <= previous);
            previous = clear.edgeAlpha(t);
        }
        assertEquals(0f, previous, 0);
        assertTrue(clear.hold(false, true, 460));
        assertFalse(clear.hold(false, true, 960));
    }
}
