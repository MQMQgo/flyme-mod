package io.github.mqmqgo.notificationlab;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Looper;
import android.service.notification.StatusBarNotification;

import java.time.Duration;
import java.util.HashSet;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import static io.github.mqmqgo.notificationlab.TestNotifications.Mode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SendServiceTest {
    private LabApp app;
    private NotificationManager manager;
    private ServiceController<SendService> service;

    @Before public void setUp() {
        app = (LabApp) RuntimeEnvironment.getApplication();
        manager = app.getSystemService(NotificationManager.class);
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    }

    @After public void done() {
        if (service != null) service.destroy();
    }

    private void start(Mode mode, boolean delayed) {
        app.mode = mode;
        app.start(delayed);
        Intent launch = shadowOf(app).getNextStartedService();
        service = Robolectric.buildService(SendService.class, launch).create().startCommand(0, 1);
    }

    private void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    @Test public void delayedPostWorksWithNoActivityAndChecksOnceFinished() {
        start(Mode.SINGLE, true);
        idle(4999);
        assertEquals(0, manager.getActiveNotifications().length);
        idle(1);
        assertEquals(1, manager.getActiveNotifications().length);
        assertNotNull(app.active);
        idle(1400);
        assertNotNull(app.reading);
        assertNull(app.active);
        assertFalse(app.checking);
        idle(60000);
        assertEquals(1, app.notifications.activeCount());
    }

    @Test public void cancelsCountdownAndNoStickyRedelivery() {
        start(Mode.SINGLE, true);
        idle(2000);
        app.stop(false);
        idle(12000);
        assertNull(app.active);
        assertEquals(0, app.notifications.activeCount());
        assertTrue(app.result.contains("取消"));
        assertEquals(SendService.START_NOT_STICKY, service.get().onStartCommand(null, 0, 2));
    }

    @Test public void priorCardsCannotMakeADismissedTestLookActive() {
        app.notifications.send(Mode.SINGLE, 0);
        start(Mode.SINGLE, false);
        assertEquals(2, app.notifications.activeCount());
        assertEquals(1, app.notifications.activeCount(app.active.ids));
        manager.cancel(app.active.ids[0]);
        idle(1500);
        assertEquals(1, app.notifications.activeCount());
        assertTrue(app.result.contains("已提交 1 条"));
        assertTrue(app.result.contains("复查时仍在栏 0 条"));
        assertTrue(app.diagnostics().contains("通知栏 1 条"));
    }

    @Test public void interruptedByPermissionRevocation() {
        start(Mode.BURST, false);
        assertEquals(1, app.notifications.activeCount());
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        idle(5000);
        assertNull(app.active);
        assertTrue(app.result.contains("关闭"));
        assertEquals(1, app.notifications.activeCount());
    }

    @Test public void burstStopsAfterThreeAndIgnoresDoubleTap() {
        start(Mode.BURST, false);
        app.start(true);
        assertNull(shadowOf(app).getNextStartedService());
        idle(1499);
        assertEquals(1, app.notifications.activeCount());
        idle(1500);
        assertEquals(2, app.notifications.activeCount());
        idle(1);
        assertEquals(3, app.notifications.activeCount());
        idle(10000);
        assertEquals(3, app.notifications.activeCount());
        assertNull(app.active);
        for (StatusBarNotification n : manager.getActiveNotifications())
            assertEquals("banner", n.getNotification().getChannelId());
    }

    @Test public void clearDuringBurstRemovesCardsAndStopsRemainingPosts() {
        start(Mode.BURST, false);
        idle(1500);
        assertEquals(2, app.notifications.activeCount());
        app.stop(true);
        idle(10000);
        assertEquals(0, app.notifications.activeCount());
        assertNull(app.active);
    }

    @Test public void stackUsesSixDistinctCardsAndQuietChannel() {
        start(Mode.PILE, false);
        idle(4000);
        var stack = manager.getNotificationChannel("stack");
        assertNull(stack.getSound());
        assertFalse(stack.shouldVibrate());
        var groups = new HashSet<String>();
        for (StatusBarNotification sbn : manager.getActiveNotifications()) {
            Notification n = sbn.getNotification();
            assertEquals("stack", n.getChannelId());
            assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility);
            assertNotNull(n.getGroup());
            assertTrue(groups.add(n.getGroup()));
            assertTrue((n.flags & Notification.FLAG_AUTO_CANCEL) != 0);
            assertNotNull(n.getSmallIcon());
        }
        assertEquals(6, groups.size());
        assertEquals(6, app.notifications.activeCount());
        assertNull(app.active);
        app.stop(true);
        assertEquals(0, app.notifications.activeCount());
    }

    @Test public void longCardHasExpandableBodyAndAppOnlyAction() {
        start(Mode.LONG, false);
        Notification n = manager.getActiveNotifications()[0].getNotification();
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(n.getChannelId()).getImportance());
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).length() > 50);
        assertEquals(1, n.actions.length);
        assertEquals(n.contentIntent, n.actions[0].actionIntent);
        assertEquals(MainActivity.class.getName(), shadowOf(n.contentIntent).getSavedIntent().getComponent().getClassName());
    }

    @Test public void disabledChannelRemainsDisabledWithoutCreatingAnother() {
        manager.deleteNotificationChannel("banner");
        start(Mode.SINGLE, false);
        assertNull(app.active);
        assertEquals(0, app.notifications.activeCount());
        assertNull(manager.getNotificationChannel("banner"));
    }
}
