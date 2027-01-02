package io.github.mqmqgo.flymemod.privacy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One bounded su connection per batch. No root daemon, temp script, or retry of a mutation. */
final class RootShell {
    record Output(int status, String body) {
        boolean ok() { return status == 0; }
    }

    interface Runner {
        List<Output> run(List<String> commands, boolean master, int seconds) throws IOException;
    }

    private static final int MAX_BYTES = 128 * 1024;
    private static final String DELIMITER = "__MQ_PRIVACY_RESULT__";

    static List<Output> run(List<String> commands, boolean master, int seconds) throws IOException {
        List<String> args = new ArrayList<>();
        args.add("su");
        if (master) args.add("-M");
        args.add("-c");
        args.add("/system/bin/sh");
        Process process;
        try {
            process = new ProcessBuilder(args).redirectErrorStream(true).start();
        } catch (IOException | SecurityException failure) {
            throw new IOException("无法启动 su，请检查 Root 管理器", failure);
        }
        return exchange(process, commands, seconds);
    }

    static String script(List<String> commands) {
        StringBuilder script = new StringBuilder("""
                export PATH=/system/bin:/system/xbin:/vendor/bin
                export LC_ALL=C
                umask 077
                [ "$(id -u)" = 0 ] || exit 67
                [ "$(cmd activity get-current-user)" = 0 ] || exit 68
                """);
        for (int i = 0; i < commands.size(); i++) {
            String tag = DELIMITER + i + ":";
            script.append("printf '").append(tag).append("begin\\n'\n(\n")
                    .append(commands.get(i)).append("\n) </dev/null\n")
                    .append("printf '\\n").append(tag).append("%s\\n' \"$?\"\n");
        }
        return script.append("exit 0\n").toString();
    }

    static List<Output> exchange(Process process, List<String> commands, int seconds) throws IOException {
        ExecutorService pipes = Executors.newFixedThreadPool(2);
        try {
            var reader = pipes.submit(() -> read(process.getInputStream()));
            var writer = pipes.submit(() -> {
                try (OutputStream input = process.getOutputStream()) {
                    input.write(script(commands).getBytes(StandardCharsets.UTF_8));
                }
                return null;
            });
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) throw new TimeoutException();
            if (process.exitValue() == 68) throw new IOException("请切换到手机的机主用户后重试");
            if (process.exitValue() != 0) {
                throw new IOException("未取得 Root 权限或 su 不兼容，请在 Root 管理器中检查授权");
            }
            writer.get(1, TimeUnit.SECONDS);
            return parse(reader.get(1, TimeUnit.SECONDS), commands.size());
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new IOException("操作已中断，请重新扫描", cancelled);
        } catch (ExecutionException failure) {
            throw new IOException("Root 返回不完整，请重新扫描", failure);
        } catch (TimeoutException timeout) {
            throw new IOException("Root 操作超时，请确认授权后重新扫描", timeout);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            pipes.shutdownNow();
        }
    }

    private static String read(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (data.size() + count > MAX_BYTES) throw new IOException("Root 输出过大");
                data.write(buffer, 0, count);
            }
            return data.toString(StandardCharsets.UTF_8.name());
        }
    }

    static List<Output> parse(String text, int size) throws IOException {
        List<Output> results = new ArrayList<>();
        int cursor = 0;
        for (int i = 0; i < size; i++) {
            String tag = DELIMITER + i + ":";
            String begin = tag + "begin\n";
            int start = text.indexOf(begin, cursor);
            int end = text.indexOf("\n" + tag, start + begin.length());
            int line = text.indexOf('\n', end + 1);
            if (start < 0 || end < 0 || line < 0) throw new IOException("Root 返回不完整，请重新扫描");
            String code = text.substring(end + 1 + tag.length(), line);
            if (!code.matches("[0-9]{1,3}")) throw new IOException("无法识别 Root 返回值");
            String body = text.substring(start + begin.length(), end);
            if (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
            results.add(new Output(Integer.parseInt(code), body));
            cursor = line + 1;
        }
        return results;
    }

    private RootShell() {}
}
