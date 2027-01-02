package io.github.mqmqgo.flymemod.privacy;

import android.content.Context;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class Hosts {
    private final String definitions, mutations;
    final List<String> domains;

    static Hosts load(Context context) throws IOException {
        return new Hosts(lines(context, "domains"), String.join("\n", lines(context, "hosts.sh")),
                String.join("\n", lines(context, "hosts-update.sh")));
    }

    private static List<String> lines(Context context, String file) throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) lines.add(line);
        }
        return lines;
    }

    Hosts(List<String> names, String functions, String changes) throws IOException {
        Set<String> unique = new LinkedHashSet<>();
        StringBuilder block = new StringBuilder("# BEGIN mqmqgo.flyme.privacy\n");
        for (String name : names) {
            if (!name.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+") || !unique.add(name)) {
                throw new IOException("域名规则不合法");
            }
            block.append("0.0.0.0 ").append(name).append('\n');
        }
        if (unique.isEmpty()) throw new IOException("域名列表为空");
        domains = List.copyOf(unique);
        block.append("# END mqmqgo.flyme.privacy");
        mutations = changes + "\n";
        definitions = "block='" + block + "'\nlines=" + (unique.size() + 2) + "\n" + functions + "\n";
    }

    String scan() {
        return definitions + "if global_ns; then echo global; else echo private; fi\ninspect_hosts";
    }

    String update(boolean restore) {
        return definitions + mutations + (restore ? "detach_hosts" : "attach_hosts");
    }

    static Reading parse(RootShell.Output result) {
        if (!result.ok()) return Reading.error("无法读取系统全局 Hosts");
        String[] lines = result.body().split("\n");
        if (lines.length != 2 || (!lines[0].equals("global") && !lines[0].equals("private"))) {
            return Reading.error("无法确认全局挂载状态");
        }
        return switch (lines[1]) {
            case "on" -> Reading.done("on", "全局挂载和规则已核对");
            case "off" -> Reading.open("off", "未挂载");
            case "occupied" -> Reading.skip("已有其他 Hosts，保留原状");
            case "changed" -> Reading.error("挂载内容已变化，请关闭开机挂载并重启");
            default -> Reading.error("无法确认规则状态");
        };
    }
}
