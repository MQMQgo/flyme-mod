package io.github.mqmqgo.flymemod.privacy;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;
import java.util.LinkedHashMap;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36}, qualifiers = "zh-rCN-w390dp-h860dp-mdpi")
public class PrivacyUiTest {
    private PrivacyApp app;
    private MainActivity activity;

    private void open(boolean simulateScan) throws Exception {
        app = (PrivacyApp) RuntimeEnvironment.getApplication();
        if (simulateScan) {
            Map<Rule, Reading> readings = new LinkedHashMap<>();
            for (Rule rule : Rule.ALL) {
                String original = switch (rule.kind()) {
                    case HOST_FILE -> "off";
                    case SWITCH -> "1";
                    case APP_OP -> "allow";
                    case LIST -> "com.example";
                    case SERVICE, PACKAGE -> "default";
                };
                readings.put(rule, new Reading(Reading.Status.AVAILABLE, original, "已开启",
                        rule.group() == Group.CARRIER));
            }
            Rule first = Rule.ALL.get(0);
            readings.put(first, Reading.done("0", "已关闭"));
            readings.put(Rule.ALL.get(1), Reading.skip("本机未找到"));
            readings.put(Rule.ALL.get(2), Reading.error("无法读取"));
            readings.put(Rule.ALL.get(3), new Reading(Reading.Status.OPTIONAL, "null", "未设置", false));
            ReflectionHelpers.setField(app, "hosts", Hosts.load(app));
            ReflectionHelpers.setField(app, "snapshot", new Protection.Snapshot(readings,
                    Map.of(first, new Change(first, "1", "0"))));
        }
        activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private AlertDialog active() {
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        return dialog;
    }

    @Test public void noAutomaticRootOrBootAndOnlyReviewBeforeAuthorization() throws Exception {
        open(false);
        assertNull(app.snapshot());
        assertFalse(app.busy());
        assertFalse(app.autoMount());
        assertEquals(View.GONE, activity.findViewById(R.id.quick).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.restore).getVisibility());
        activity.findViewById(R.id.scroll).findViewWithTag(Group.CARRIER).performClick();
        assertEquals("授权并扫描", active().getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        active().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(app.busy());
        assertFalse(app.setAutoMount(true));
    }

    @Test public void commonPreviewExcludesEverythingExceptAvailableBasicChoices() throws Exception {
        open(true);
        activity.findViewById(R.id.quick).performClick();
        AlertDialog dialog = active();
        int count = 0;
        for (Rule rule : Rule.ALL) {
            View row = dialog.getWindow().getDecorView().findViewWithTag(rule);
            boolean included = rule.group().basic && app.snapshot().get(rule).status() == Reading.Status.AVAILABLE;
            assertEquals(rule.title(), included, row != null);
            if (included) {
                count++;
                assertTrue(row.performClick());
            }
        }
        assertEquals(17, count);
        assertFalse(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        assertFalse(app.busy());
    }

    @Test public void advancedGroupsStartUncheckedAndRestorationOnlyListsBackedUpItems() throws Exception {
        open(true);
        for (Group group : Group.values()) {
            if (group.basic) continue;
            activity.review(group, false);
            AlertDialog dialog = active();
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            assertFalse(positive.isEnabled());
            Rule first = Rule.ALL.stream().filter(r -> group == r.group()).findFirst().orElseThrow();
            dialog.getWindow().getDecorView().findViewWithTag(first).performClick();
            assertTrue(positive.isEnabled());
            dialog.dismiss();
        }
        activity.findViewById(R.id.restore).performClick();
        AlertDialog dialog = active();
        for (Rule rule : Rule.ALL) {
            assertEquals(rule.equals(Rule.ALL.get(0)),
                    dialog.getWindow().getDecorView().findViewWithTag(rule) != null);
        }
    }

    @Test public void authorizePreviewApplyAndRestoreThroughTheActualButtons() throws Exception {
        open(false);
        // Only the Android device is simulated. Exercise the controller, private journal and dialogs.
        Rule first = Rule.ALL.get(0);
        var state = new LinkedHashMap<Rule, Reading>();
        state.put(first, Reading.open("1", "已开启"));
        var device = new Protection.Device() {
            public Map<Rule, Reading> scan() { return Map.copyOf(state); }
            public void write(java.util.List<Change> changes, boolean undo) {
                assertEquals(1, changes.size());
                assertEquals(first, changes.get(0).rule());
                state.put(first, undo ? Reading.open("1", "已开启") : Reading.done("0", "已关闭"));
            }
        };
        var journal = new Journal(app.getNoBackupFilesDir());
        ReflectionHelpers.setField(app, "hosts", Hosts.load(app));
        ReflectionHelpers.setField(app, "engine", new Protection(journal, device));
        activity.findViewById(R.id.scan).performClick();
        waitForWorker();
        assertTrue(journal.read().isEmpty());
        activity.findViewById(R.id.quick).performClick();
        active().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(state.get(first).matches("1"));
        assertTrue(journal.read().isEmpty());
        activity.findViewById(R.id.quick).performClick();
        active().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        waitForWorker();
        assertTrue(state.get(first).matches("0"));
        assertEquals("1", journal.read().get(first).original());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.restore).getVisibility());
        activity.findViewById(R.id.restore).performClick();
        active().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        waitForWorker();
        assertTrue(state.get(first).matches("1"));
        assertTrue(journal.read().isEmpty());
        assertEquals(View.GONE, activity.findViewById(R.id.restore).getVisibility());
    }

    private void waitForWorker() throws Exception {
        shadowOf(Looper.getMainLooper()).idle();
        java.util.concurrent.ExecutorService worker = ReflectionHelpers.getField(app, "worker");
        worker.submit(() -> {}).get(4, java.util.concurrent.TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(app.busy());
        assertFalse(app.message(), app.error());
    }

    @Test public void rootFailureHidesOldActionsAndKeepsRetryAvailable() throws Exception {
        open(true);
        ReflectionHelpers.setField(app, "snapshot", null);
        ReflectionHelpers.setField(app, "error", true);
        ReflectionHelpers.setField(app, "message", "未取得 Root 权限");
        ReflectionHelpers.callInstanceMethod(activity, "render");
        assertEquals(View.GONE, activity.findViewById(R.id.quick).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.restore).getVisibility());
        assertEquals("重试扫描", ((Button) activity.findViewById(R.id.scan)).getText().toString());
        assertEquals("未取得 Root 权限", ((TextView) activity.findViewById(R.id.summary)).getText().toString());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w390dp-h860dp-xhdpi")
    public void aboutDay() throws Exception {
        checkAbout("about-light");
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w320dp-h680dp-night-xhdpi")
    public void aboutNight() throws Exception {
        checkAbout("about-dark");
    }

    private void checkAbout(String mode) throws Exception {
        open(false);
        activity.findViewById(R.id.about).performClick();
        AlertDialog dialog = active();
        TextView version = dialog.findViewById(R.id.about_version);
        assertTrue(version.getText().toString().contains(BuildConfig.VERSION_NAME));
        View screen = dialog.getWindow().getDecorView();
        saveSnapshot(screen, mode, screen.getWidth(), screen.getHeight());
        checkContributor(dialog, R.id.maintainer, "MQMQgo", R.drawable.mqmqgo_avatar, "https://github.com/MQMQgo");
        checkContributor(dialog, R.id.codex, "OpenAI Codex", R.drawable.codex_avatar, "https://openai.com/codex/");
        checkContributor(dialog, R.id.upstream, "Rikumi", R.drawable.rikumi_avatar, "https://github.com/rikumi");
        assertNull(app.snapshot());
        assertFalse(app.busy());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        TextView licenses = active().findViewById(android.R.id.message);
        assertTrue(licenses.getText().toString().contains("Rikumi"));
        assertTrue(licenses.getText().toString().contains("LobeHub"));
    }

    private void checkContributor(AlertDialog dialog, int id, String name, int avatar, String link) {
        View row = dialog.findViewById(id);
        ImageView image = row.findViewById(R.id.symbol);
        assertEquals(activity.dp(40), image.getWidth());
        assertEquals(image.getWidth(), image.getHeight());
        int size = image.getWidth();
        Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        image.draw(new Canvas(result));
        Bitmap source = BitmapFactory.decodeResource(activity.getResources(), avatar);
        assertEquals(source.getHeight(), source.getWidth());
        Bitmap expected = Bitmap.createScaledBitmap(source, size, size, true);
        for (int x : new int[] {size / 8, size * 7 / 8}) {
            for (int y : new int[] {size / 8, size * 7 / 8}) {
                assertEquals(0, Color.alpha(result.getPixel(x, y)));
            }
        }
        // A JPEG can be opaque while the clipped target always has an alpha channel.
        int inset = size / 4, width = size / 2;
        int[] original = new int[width * width], drawn = new int[width * width];
        expected.getPixels(original, 0, width, inset, inset, width, width);
        result.getPixels(drawn, 0, width, inset, inset, width, width);
        assertArrayEquals(name, original, drawn);
        TextView title = row.findViewById(R.id.title);
        assertEquals(name, title.getText().toString());
        assertEquals(1, title.getLineCount());
        assertTrue(row.performClick());
        Intent opened = shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_VIEW, opened.getAction());
        assertEquals(link, opened.getDataString());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void day() throws Exception {
        open(false);
        snapshot("light", 390, 860);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-night-mdpi")
    public void night() throws Exception {
        open(true);
        snapshot("dark", 360, 800);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "zh-rCN-w320dp-h680dp-mdpi")
    public void compact() throws Exception {
        open(true);
        snapshot("small", 320, 680);
    }

    private void snapshot(String mode, int w, int h) throws Exception {
        View screen = activity.findViewById(R.id.scroll);
        screen.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, w, h);
        assertTrue(activity.findViewById(R.id.scan).getHeight() >= 48);
        assertEquals(1, ((Button) activity.findViewById(R.id.scan)).getLineCount());
        for (Group group : Group.values()) {
            LinearLayout row = screen.findViewWithTag(group);
            assertTrue(row.getHeight() >= 64);
            TextView heading = row.findViewById(R.id.title);
            assertTrue(heading.getWidth() > 160);
        }
        saveSnapshot(screen, mode, w, h);
    }

    private void saveSnapshot(View screen, String mode, int w, int h) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(activity.getColor(R.color.page));
        screen.draw(canvas);
        File directory = new File("build/privacy-screens");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(directory, mode + Build.VERSION.SDK_INT + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }
}
