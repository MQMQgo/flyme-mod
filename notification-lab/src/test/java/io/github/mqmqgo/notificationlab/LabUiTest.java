package io.github.mqmqgo.notificationlab;

import android.Manifest;
import android.app.NotificationManager;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, qualifiers = "zh-rCN-w390dp-h860dp-mdpi")
public final class LabUiTest {
    private LabApp app;
    private MainActivity activity;

    @Before public void setUp() {
        app = (LabApp) RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        idle(0);
    }

    private void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }
    private void click(int id) {
        View target = activity.findViewById(id);
        assertTrue(target.isEnabled());
        target.performClick(); // RadioButton changes its checked state even without an OnClickListener.
    }
    private String text(int id) { return ((TextView) activity.findViewById(id)).getText().toString(); }

    @Test public void sendingIsIndependentOfTheModule() {
        assertEquals("未找到 Flyme mod 精简版", text(R.id.status));
        assertEquals("已允许", text(R.id.permission_value));
        assertEquals("高优先级", text(R.id.channel_value));
        click(R.id.send);
        Intent intent = shadowOf(app).getNextStartedService();
        assertEquals(SendService.class.getName(), intent.getComponent().getClassName());
        var service = Robolectric.buildService(SendService.class, intent).create().startCommand(0, 1);
        assertEquals(1, app.notifications.activeCount());
        idle(1600);
        assertNull(app.active);
        assertEquals("通知栏 1 条", text(R.id.count));
        assertEquals("未找到 Flyme mod 精简版", text(R.id.status));
        click(R.id.copy);
        String report = app.getSystemService(ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString();
        assertTrue(report.contains("已提交 1 条"));
        assertFalse(report.contains("观察卡片中央"));
        click(R.id.clear);
        assertEquals(0, app.notifications.activeCount());
        service.destroy();
    }

    @Test public void switchModesAndOpenTheRightChannel() {
        click(R.id.pile);
        assertEquals(TestNotifications.Mode.PILE, app.mode);
        assertEquals("堆叠渠道", text(R.id.channel_name));
        click(R.id.channel);
        Intent stack = shadowOf(activity).getNextStartedActivity();
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, stack.getAction());
        assertEquals("stack", stack.getStringExtra(Settings.EXTRA_CHANNEL_ID));
        assertEquals(app.getPackageName(), stack.getStringExtra(Settings.EXTRA_APP_PACKAGE));
        click(R.id.expanded);
        click(R.id.channel);
        assertEquals("banner", shadowOf(activity).getNextStartedActivity().getStringExtra(Settings.EXTRA_CHANNEL_ID));
        click(R.id.dnd);
        assertEquals("android.settings.ZEN_MODE_SETTINGS", shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test public void denialDoesNotPostAndSettingsCanBeOpened() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        click(R.id.send);
        var request = shadowOf(activity).getLastRequestedPermission();
        assertArrayEquals(new String[]{Manifest.permission.POST_NOTIFICATIONS}, request.requestedPermissions);
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                new int[]{PackageManager.PERMISSION_DENIED});
        assertNull(app.active);
        assertNull(shadowOf(app).getNextStartedService());
        assertEquals("未开启", text(R.id.permission_value));
        click(R.id.permission);
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test public void grantResumesOnlyTheRequestedAction() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        click(R.id.delay);
        var request = shadowOf(activity).getLastRequestedPermission();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                new int[]{PackageManager.PERMISSION_GRANTED});
        assertNotNull(app.active);
        assertEquals(5, app.active.remaining);
        assertEquals("取消发送", text(R.id.delay));
        click(R.id.delay);
        assertNull(app.active);
        assertEquals(0, app.notifications.activeCount());
    }

    @Test public void globalBlockDoesNotStartService() {
        NotificationManager manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        shadowOf(manager).setNotificationsEnabled(false);
        click(R.id.send);
        assertNull(app.active);
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void dayWindow() throws Exception {
        showVersion();
        app.reading = GlassProbe.decode(0x1f2);
        app.checkedAt = "10:42:16";
        app.changed();
        snapshot("day", 390, 860);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-night-mdpi")
    public void nightWindow() throws Exception {
        showVersion();
        app.reading = GlassProbe.decode(0x72);
        app.checkedAt = "21:37:08";
        app.changed();
        click(R.id.pile);
        snapshot("night", 360, 800);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w320dp-h680dp-mdpi")
    public void compactWindowBeforePermissionGrant() throws Exception {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        app.changed();
        assertEquals("未开启", text(R.id.permission_value));
        snapshot("compact", 320, 680);
    }

    private void showVersion() {
        PackageInfo info = new PackageInfo();
        info.packageName = GlassProbe.MODULE;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = info.packageName;
        info.applicationInfo.uid = 12112;
        info.versionName = "1.8.2-mq.20";
        shadowOf(app.getPackageManager()).installPackage(info);
    }

    private void snapshot(String mode, int w, int h) throws Exception {
        View v = activity.findViewById(R.id.scroll);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(activity.getColor(R.color.canvas));
        v.draw(canvas);
        File directory = new File("build/notification-screens");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(directory, mode + Build.VERSION.SDK_INT + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        Button send = activity.findViewById(R.id.send);
        assertTrue(send.getWidth() > 100);
        assertTrue(send.getHeight() >= 48);
        assertEquals(1, send.getLineCount());
        assertEquals(1, ((Button)activity.findViewById(R.id.delay)).getLineCount());
    }
}
