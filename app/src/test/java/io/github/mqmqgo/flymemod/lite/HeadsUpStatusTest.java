package io.github.mqmqgo.flymemod.lite;

public final class HeadsUpStatusTest {
    public static void main(String[] args) {
        HeadsUpStatus.clear();
        int empty = HeadsUpStatus.report(true, true, true);
        assert empty == 0;
        assert HeadsUpStatus.describe(empty).contains("已连接");
        assert HeadsUpStatus.describe(empty).contains("尚未识别");
        assert HeadsUpStatus.describe(HeadsUpStatus.report(false, false, false)).contains("正在加载");
        assert HeadsUpStatus.describe(HeadsUpStatus.report(true, false, true)).contains("尚未同步");
        assert HeadsUpStatus.describe(HeadsUpStatus.report(true, true, false)).contains("接口未就绪");

        String[] routes = {"通知行", "卡片背景", "独立悬浮背景", "推送视图", "推送背景", "横屏悬浮窗"};
        for (int path = 1; path <= routes.length; path++) {
            HeadsUpStatus status = new HeadsUpStatus();
            status.measure(path, false);
            String prefix = routes[path - 1] + " · ";
            assert message().equals(prefix + "未取得可见区域");
            status.measure(path, true);
            assert message().equals(prefix + "玻璃图层未就绪");
            status.layerReady();
            assert message().equals(prefix + "未收到玻璃合成区域");
            status.inBatch();
            if (path != HeadsUpStatus.LANDSCAPE) {
                assert message().equals(prefix + "底色未绘制");
                status.drewFill();
            }
            assert message().equals(prefix + "已提交玻璃合成区域");
            assert HeadsUpStatus.report(true, false, true) < 0;
        }
        // Late stage updates from an earlier popup cannot replace a newer one.
        HeadsUpStatus old = new HeadsUpStatus();
        old.measure(HeadsUpStatus.PUSH_VIEW, true);
        HeadsUpStatus current = new HeadsUpStatus();
        current.measure(HeadsUpStatus.ROW, true);
        old.layerReady();
        old.drewFill();
        old.inBatch();
        assert message().equals("通知行 · 玻璃图层未就绪");
        current.layerReady();
        current.declined();
        assert current.needsDispatch();
        assert message().equals("通知行 · 窗口未接收玻璃，保留系统背景");
        long first = current.beginSubmission();
        assert !current.needsDispatch();
        assert first > 0 && !current.accepted();
        assert current.beginSubmission() == 0;
        assert message().contains("窗口尚未确认");
        current.withdrawn();
        long second = current.beginSubmission();
        assert second != first;
        assert !current.committed(first);
        assert !current.accepted();
        assert current.committed(second);
        assert current.accepted() && !current.committed(second);
        assert current.beginSubmission() == 0;
        assert message().equals("通知行 · 底色未绘制");
        current.drewFill();
        assert message().equals("通知行 · 窗口已确认玻璃提交");
        current.declined();
        assert message().contains("保留系统背景");
        long rejected = current.beginSubmission();
        current.declined();
        assert !current.committed(rejected);
        assert !current.accepted();
        current.inBatch();
        assert current.accepted() && !current.needsDispatch();
        assert message().equals("通知行 · 已提交玻璃合成区域");
        current.withdrawn();
        assert !current.accepted();
        assert message().equals("通知行 · 已提交玻璃合成区域");
        HeadsUpStatus.clear();
        current.layerReady();
        assert HeadsUpStatus.snapshot() == 0;
        System.out.println("HeadsUpStatusTest passed");
    }

    private static String message() {
        return HeadsUpStatus.describe(HeadsUpStatus.report(true, true, true));
    }
}
