package io.github.mqmqgo.flymemod.lite;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBinder;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, application = Application.class, manifest = Config.NONE)
public final class HeadsUpCheckTest {
    private static final int UI_UID = 10223, HOME_UID = 10284;
    private final List<String> answers = new ArrayList<>();
    private Application app;
    private ContentResolver resolver;
    private SettingsProvider provider;
    private ShadowLooper main;
    private int refreshes;
    private Runnable cancel;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        main = shadowOf(Looper.getMainLooper());
        resolver = app.getContentResolver();
        install(HeadsUpCheck.SYSTEM_UI, UI_UID);
        install("com.meizu.flyme.launcher", HOME_UID);
        provider = Robolectric.buildContentProvider(SettingsProvider.class)
                .create(ModuleSettings.URI.getAuthority()).get();
        shadowOf(app).grantPermissions(HeadsUpCheck.PERMISSION);
        resolver.registerContentObserver(ModuleSettings.URI, false,
                new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override public void onChange(boolean self) { refreshes++; }
                });
    }

    private void install(String pkg, int uid) {
        PackageInfo info = new PackageInfo();
        info.packageName = pkg;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = pkg;
        info.applicationInfo.uid = uid;
        shadowOf(app.getPackageManager()).installPackage(info);
    }

    @After public void tearDown() {
        if (cancel != null) cancel.run();
        ShadowBinder.setCallingUid(Process.myUid());
    }

    private void check() {
        cancel = HeadsUpCheck.request(app, answers::add);
        main.idle();
    }

    private Cursor readSettings(int uid) {
        ShadowBinder.setCallingUid(uid);
        // A system attribution context may report "android". Only the UID is authoritative.
        shadowOf(provider).setCallingPackage(uid == UI_UID ? "android" : HeadsUpCheck.SYSTEM_UI);
        Cursor row = resolver.query(ModuleSettings.URI, null, null, null, null);
        assertNotNull(row);
        assertTrue(row.moveToFirst());
        assertTrue(row.getExtras().isEmpty());
        return row;
    }

    @Test public void connectedBeforeFirstPopupDoesNotReloadSettings() {
        HeadsUpCheck.register(app, () -> 0);
        check();
        assertEquals(List.of(HeadsUpStatus.describe(0)), answers);
        Intent request = shadowOf(app).getBroadcastIntents().stream()
                .filter(i -> HeadsUpCheck.ACTION.equals(i.getAction())).findFirst().orElseThrow();
        assertEquals(HeadsUpCheck.SYSTEM_UI, request.getPackage());
        assertNull(request.getExtras());
        main.idleFor(Duration.ofSeconds(15));
        assertEquals(0, refreshes);
        assertEquals(1, answers.size());
    }

    @Test public void filteredBroadcastAndDeferredSettingsObserverStillGetOneResult() {
        // Robolectric accepts either the packaged manifest grant or a process grant.
        // Model a sender without either, even when UI tests load the real app resources.
        install(app.getPackageName(), Process.myUid());
        shadowOf(app).denyPermissions(HeadsUpCheck.PERMISSION);
        assertEquals(PackageManager.PERMISSION_DENIED,
                app.getPackageManager().checkPermission(HeadsUpCheck.PERMISSION, app.getPackageName()));
        assertEquals(PackageManager.PERMISSION_DENIED, app.checkSelfPermission(HeadsUpCheck.PERMISSION));
        HeadsUpCheck.register(app, () -> { throw new AssertionError("Missing signature permission"); });
        check();
        main.idleFor(Duration.ofSeconds(11));
        assertTrue(answers.isEmpty());
        assertEquals(1, refreshes);
        try (Cursor row = readSettings(UI_UID)) {
            HeadsUpCheck.replyIfRequested(app, row, () -> HeadsUpStatus.CARD);
            HeadsUpCheck.replyIfRequested(app, row, () -> HeadsUpStatus.ROW);
        }
        main.idleFor(Duration.ofSeconds(5));
        assertEquals(List.of(HeadsUpStatus.describe(HeadsUpStatus.CARD)), answers);
        try (Cursor row = readSettings(UI_UID)) {
            assertEquals(-1, row.getColumnIndex(HeadsUpCheck.COLUMN));
        }
    }

    @Test public void defaultBroadcastResultIsNotAConnection() {
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) { setResultCode(0); }
        }, new IntentFilter(HeadsUpCheck.ACTION), Context.RECEIVER_NOT_EXPORTED);
        check();
        main.idleFor(Duration.ofSeconds(2));
        assertTrue(answers.isEmpty());
        assertEquals(1, refreshes);
    }

    @Test public void launcherCannotReadOrAnswerFallbackEvenWithSystemUiPackageString() {
        check();
        main.idleFor(Duration.ofSeconds(2));
        String id;
        try (Cursor row = readSettings(UI_UID)) {
            id = row.getString(row.getColumnIndexOrThrow(HeadsUpCheck.COLUMN));
        }
        try (Cursor row = readSettings(HOME_UID)) {
            assertEquals(-1, row.getColumnIndex(HeadsUpCheck.COLUMN));
            assertThrows(SecurityException.class, () -> provider.call(HeadsUpCheck.ACTION, id, new Bundle()));
        }
        assertTrue(answers.isEmpty());
    }

    @Test public void cancelledCheckAndLateReplyCannotCompleteNextCheck() {
        check();
        main.idleFor(Duration.ofSeconds(2));
        try (Cursor old = readSettings(UI_UID)) {
            cancel.run();
            check();
            main.idleFor(Duration.ofSeconds(2));
            HeadsUpCheck.replyIfRequested(app, old, () -> HeadsUpStatus.ROW);
            main.idle();
            assertTrue(answers.isEmpty());
            try (Cursor current = readSettings(UI_UID)) {
                HeadsUpCheck.replyIfRequested(app, current, () -> HeadsUpStatus.PUSH_VIEW);
            }
            main.idleFor(Duration.ofSeconds(14));
            assertEquals(List.of(HeadsUpStatus.describe(HeadsUpStatus.PUSH_VIEW)), answers);
        }
    }

    @Test public void timeoutLeavesButtonRetryableWithoutGuessingActivationState() {
        check();
        main.idleFor(Duration.ofSeconds(14));
        assertEquals(1, answers.size());
        assertFalse(answers.get(0).contains("重启"));
        assertFalse(answers.get(0).contains("启用模块"));
        HeadsUpCheck.register(app, () -> 0);
        check();
        assertEquals(HeadsUpStatus.describe(0), answers.get(1));
    }
}
