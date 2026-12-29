package io.github.mqmqgo.notificationlab;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class GlassProbeTest {
    private LabApp app;
    private GlassProbe probe;
    private final List<GlassProbe.Reading> readings = new ArrayList<>();
    private int requests;

    @Before public void setUp() throws Exception {
        app = (LabApp) RuntimeEnvironment.getApplication();
        probe = app.probe;
        PackageManager pm = app.getPackageManager();
        PackageInfo self = pm.getPackageInfo(app.getPackageName(), PackageManager.GET_SIGNATURES);
        self.signatures = new Signature[]{new Signature("01ab")};
        shadowOf(pm).installPackage(self);
        installModule("01ab");
        shadowOf(app).grantPermissions(GlassProbe.PERMISSION);
    }

    private void installModule(String signature) {
        PackageInfo info = new PackageInfo();
        info.packageName = GlassProbe.MODULE;
        info.versionName = "1.8.2-mq.14";
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = info.packageName;
        info.applicationInfo.uid = 12112;
        info.signatures = new Signature[]{new Signature(signature)};
        shadowOf(app.getPackageManager()).installPackage(info);
    }

    private void receiver(IntSupplier reply) {
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                assertTrue(isOrderedBroadcast());
                assertEquals(GlassProbe.SYSTEM_UI, intent.getPackage());
                assertEquals(GlassProbe.ACTION, intent.getAction());
                assertNull(intent.getExtras());
                requests++;
                setResultCode(reply.getAsInt());
            }
        }, new IntentFilter(GlassProbe.ACTION), GlassProbe.PERMISSION, null, Context.RECEIVER_EXPORTED);
    }

    private void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    @Test public void untaggedZeroDoesNotPretendToBeConnected() {
        receiver(() -> 0);
        probe.read(readings::add);
        idle(3100);
        assertTrue(readings.isEmpty());
        assertEquals(2, requests);
        idle(101);
        assertEquals(1, readings.size());
        assertNull(readings.get(0).code());
        assertTrue(readings.get(0).title().contains("未收到"));
    }

    @Test public void signedReplyWithZeroAndNegativeStatus() {
        receiver(() -> GlassProbe.REPLY_TAG | (requests == 1 ? 0 : 0xfffd));
        probe.read(readings::add);
        idle(10);
        assertEquals(Integer.valueOf(0), readings.get(0).code());
        probe.read(readings::add);
        idle(6000);
        assertEquals(2, requests);
        assertEquals(Integer.valueOf(-3), readings.get(1).code());
    }

    @Test public void cancelAndRetryDoNotOverwriteNewerResult() {
        BroadcastReceiver.PendingResult[] late = new BroadcastReceiver.PendingResult[1];
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (late[0] == null) {
                    setResultCode(GlassProbe.REPLY_TAG | 0x72);
                    late[0] = goAsync();
                } else setResultCode(GlassProbe.REPLY_TAG | 0x1f2);
            }
        }, new IntentFilter(GlassProbe.ACTION), GlassProbe.PERMISSION, null, Context.RECEIVER_EXPORTED);
        probe.read(readings::add);
        idle(10);
        assertNotNull(late[0]);
        probe.cancel();
        probe.read(readings::add);
        idle(100);
        assertEquals(1, readings.size());
        late[0].finish();
        idle(10000);
        assertEquals(1, readings.size());
        var result = readings.get(0);
        assertEquals("窗口已确认玻璃提交", result.title());
        assertTrue(result.detail().startsWith("卡片背景"));
        assertEquals(GlassProbe.Tone.OK, result.tone());
    }

    @Test public void wrongSenderPermissionIsReportedBeforeSending() {
        shadowOf(app).denyPermissions(GlassProbe.PERMISSION);
        receiver(() -> 0);
        probe.read(readings::add);
        idle(5000);
        assertEquals("未获得检测权限", readings.get(0).title());
        assertEquals(0, requests);
    }

    @Test public void differentCertificateCannotBeUsedForDiagnostics() {
        installModule("a20b");
        receiver(() -> 0);
        probe.read(readings::add);
        idle(5000);
        assertEquals("模块签名不同", readings.get(0).title());
        assertEquals(0, requests);
    }

    @Test public void reportsAllKnownRoutesAndStages() {
        for (int i = 1; i <= 6; i++) {
            assertEquals("未取得可见区域", GlassProbe.decode(i).title());
            assertEquals("玻璃图层未就绪", GlassProbe.decode(0x10 | i).title());
            assertEquals("未收到玻璃合成区域", GlassProbe.decode(0x70 | i).title());
            assertEquals("窗口未接收玻璃", GlassProbe.decode(0x230 | i).title());
            assertTrue(GlassProbe.decode(0x430 | i).pending());
            assertEquals("已提交玻璃合成区域", GlassProbe.decode(0xf0 | i).title());
            assertEquals("窗口已确认玻璃提交", GlassProbe.decode(0x1f0 | i).title());
        }
        assertEquals("底色未绘制", GlassProbe.decode(0x1b2).title());
        assertEquals("窗口已确认玻璃提交", GlassProbe.decode(0x1b6).title());
        assertEquals("无法解析绘制状态", GlassProbe.decode(0x1234).title());
        assertEquals("无法解析绘制状态", GlassProbe.decode(-5).title());
    }

    @Test public void noFalseAttributionForUnchangedResults() {
        receiver(() -> GlassProbe.REPLY_TAG | 0x1f2);
        app.check(null);
        idle(10);
        assertFalse(app.unchanged);
        app.check(null);
        idle(10);
        assertTrue(app.unchanged);
        assertTrue(app.diagnostics().contains("0x01F2"));
        assertTrue(app.diagnostics().contains("无法关联具体通知"));
    }

    @Test public void reentryRefreshesOnlyAfterRecentResultIsStale() {
        receiver(() -> GlassProbe.REPLY_TAG | (requests == 1 ? 0x72 : 0x1f2));
        app.refreshIfStale();
        idle(100);
        app.refreshIfStale();
        idle(100);
        assertEquals(1, requests);
        assertEquals("未收到玻璃合成区域", app.reading.title());
        idle(5200);
        app.refreshIfStale();
        idle(20);
        assertEquals(2, requests);
        assertEquals("窗口已确认玻璃提交", app.reading.title());
    }
}
