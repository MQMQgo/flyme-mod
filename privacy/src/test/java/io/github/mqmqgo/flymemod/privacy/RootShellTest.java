package io.github.mqmqgo.flymemod.privacy;

import java.io.IOException;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class RootShellTest {
    @Test public void multipleCommandsAreFramedWithoutLosingEmptySettings() throws Exception {
        String script = RootShell.script(List.of("echo", "echo null", "printf 'one\\ntwo\\n'", "exit 2"));
        String output = shell(script);
        var values = RootShell.parse("su banner\n" + output, 4);
        assertEquals("", values.get(0).body());
        assertEquals("null", values.get(1).body());
        assertEquals("one\ntwo", values.get(2).body());
        assertEquals(2, values.get(3).status());
        assertFalse(values.get(3).ok());
        assertThrows(IOException.class, () -> RootShell.parse(output, 5));
        assertThrows(IOException.class, () -> RootShell.parse(output.substring(0, output.length() - 2), 4));
    }

    @Test public void batchesDoNotRunAsSecondaryUserOrWithoutRoot() throws Exception {
        for (String denied : List.of("id() { echo 2000; };", "cmd() { echo 10; };")) {
            String script = "id() { echo 0; }; cmd() { echo 0; }; " + denied
                    + "\n" + RootShell.script(List.of("echo MUST_NOT_RUN"));
            Process p = new ProcessBuilder("sh", "-c", script).start();
            assertNotEquals(0, p.waitFor());
            assertEquals("", new String(p.getInputStream().readAllBytes()));
        }
    }

    @Test public void deniedHungOrMalformedSuCannotCountAsSuccess() throws Exception {
        List<String> commands = List.of("echo unused");
        for (String code : List.of("exit 1", "exit 68", "echo denied", "exec sleep 8")) {
            Process p = new ProcessBuilder("sh", "-c", code).start();
            assertThrows(IOException.class, () -> RootShell.exchange(p, commands, 1));
            assertTrue(p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test public void shellCanRoundTripFullBatchesThroughStdin() throws Exception {
        List<String> queries = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) queries.add("echo item" + i);
        // Use a local fake shell, never invoke su nor any device command.
        Process p = new ProcessBuilder("sh", "-c",
                "{ echo 'id() { echo 0; }; cmd() { echo 0; };'; cat; } | sh").start();
        var result = RootShell.exchange(p, queries, 3);
        assertEquals(40, result.size());
        assertEquals("item39", result.get(39).body());
    }

    @Test public void staleOrMissingKeyDoesNotCauseAnUnconditionalWrite() throws Exception {
        Rule target = Rule.ALL.get(0);
        Change change = new Change(target, "1", "0");
        String edit = Commands.update(change, false);
        for (String value : List.of("1", "0", "null", "unsupported")) {
            String fake = "settings() { if [ \"$3\" = get ]; then echo " + value
                    + "; else echo \"edited $*\"; fi; }\n";
            String output = shell(RootShell.script(List.of(fake + edit)));
            var response = RootShell.parse(output, 1).get(0);
            assertEquals(value.equals("1"), response.ok());
            assertEquals(value.equals("1"), response.body().contains("edited"));
        }
    }

    static String shell(String script) throws Exception {
        Process p = new ProcessBuilder("sh", "-c", "id() { echo 0; }; cmd() { echo 0; };\n" + script)
                .redirectErrorStream(true).start();
        String result = new String(p.getInputStream().readAllBytes());
        assertEquals(result, 0, p.waitFor());
        return result;
    }
}
