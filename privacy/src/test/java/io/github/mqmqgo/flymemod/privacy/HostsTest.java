package io.github.mqmqgo.flymemod.privacy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Exercise the actual scripts against a private temporary directory. Bind mounts are hard links. */
public class HostsTest {
    @org.junit.Rule public TemporaryFolder temporary = new TemporaryFolder();
    private static final String BASE = "127.0.0.1 localhost\n::1 localhost\n192.0.2.10 local.test";
    private Hosts hosts;
    private Path directory;
    private Path live;

    @Before public void setUp() throws Exception {
        directory = temporary.getRoot().toPath();
        live = directory.resolve("system");
        Files.writeString(live, BASE);
        Files.writeString(directory.resolve("mountinfo"), "");
        Path assets = Path.of("src/main/assets");
        String common = Files.readString(assets.resolve("hosts.sh"))
                .replace("/data/adb/io.github.mqmqgo.flymemod.privacy", "$sandbox/owner")
                .replace("/system/etc/hosts", "$sandbox/system")
                .replace("/proc/1/root$dst", "$dst")
                .replace("/proc/1/mountinfo", "\"$sandbox/mountinfo\"")
                .replace("= 0:700", "= \"$(id -u):700\"")
                .replace("readlink /proc/1/ns/mnt", "echo test")
                .replace("readlink /proc/self/ns/mnt", "echo test");
        String edits = Files.readString(assets.resolve("hosts-update.sh"))
                .replace("mount --bind", "simulate_bind")
                .replace("umount ", "simulate_detach ")
                .replace("chown 0:0", "test -f")
                .replace("$(getenforce)", "Disabled");
        assertFalse(common.contains("/proc/") || common.contains("/data/") || common.contains("/system/"));
        assertFalse(edits.contains("mount ") || edits.contains("chown ") || edits.contains(" --bind"));
        hosts = new Hosts(Files.readAllLines(assets.resolve("domains")), common, edits);
    }

    private RootShell.Output run(String command) throws Exception {
        String prefix = """
                simulate_bind() {
                    mv "$2" "$sandbox/base" && ln "$1" "$2" &&
                    echo "1 2 3 4 $2 rw" > "$sandbox/mountinfo"
                }
                simulate_detach() {
                    mv "$sandbox/base" "$1" && : > "$sandbox/mountinfo"
                }
                """;
        ProcessBuilder shell = new ProcessBuilder("sh", "-c", prefix + command).redirectErrorStream(true);
        shell.environment().put("sandbox", directory.toString());
        Process p = shell.start();
        String body = new String(p.getInputStream().readAllBytes()).stripTrailing();
        return new RootShell.Output(p.waitFor(), body);
    }

    @Test public void mountVerifyAndRestorePreserveOriginalFileExactly() throws Exception {
        assertTrue(Hosts.parse(run(hosts.scan())).matches("off"));
        assertFalse(Files.exists(directory.resolve("owner")));
        assertFalse(hosts.scan().contains("mount --bind"));
        assertFalse(hosts.scan().contains("rm -f"));
        var attach = run(hosts.update(false));
        assertTrue(attach.body(), attach.ok());
        assertTrue(Hosts.parse(run(hosts.scan())).matches("on"));
        String mounted = Files.readString(live);
        assertTrue(mounted.startsWith(BASE + "\n"));
        for (String domain : hosts.domains) assertTrue(mounted.contains("0.0.0.0 " + domain + "\n"));
        assertFalse(run(hosts.update(false)).ok());
        assertTrue(run(hosts.update(true)).ok());
        assertEquals(BASE, Files.readString(live));
        assertFalse(Files.exists(directory.resolve("owner")));
        assertTrue(Hosts.parse(run(hosts.scan())).matches("off"));
    }

    @Test public void anotherMountOrLegacyMarkerNeverGetsOverwrittenOrRemoved() throws Exception {
        Files.writeString(directory.resolve("mountinfo"), "1 2 3 4 " + live + " rw\n");
        assertEquals(Reading.Status.SKIPPED, Hosts.parse(run(hosts.scan())).status());
        assertFalse(run(hosts.update(false)).ok());
        assertFalse(run(hosts.update(true)).ok());
        assertEquals(BASE, Files.readString(live));
        Files.writeString(directory.resolve("mountinfo"), "");
        Files.writeString(live, BASE + "\n# BEGIN flymemod_privacy_hosts\n");
        assertFalse(run(hosts.update(false)).ok());
        assertFalse(run(hosts.update(true)).ok());
        assertFalse(Files.exists(directory.resolve("owner")));
    }

    @Test public void replacedMountIsNotOursEvenIfItCopiedEveryRule() throws Exception {
        assertTrue(run(hosts.update(false)).ok());
        Path foreign = directory.resolve("foreign");
        Files.copy(live, foreign);
        Files.move(foreign, live, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertFalse(run(hosts.update(true)).ok());
        assertEquals(Reading.Status.SKIPPED, Hosts.parse(run(hosts.scan())).status());
        assertTrue(Files.exists(live));
    }

    @Test public void missingRuleOrSymlinkInvalidatesOwnership() throws Exception {
        assertTrue(run(hosts.update(false)).ok());
        Files.writeString(live, Files.readString(live).replace("0.0.0.0 uxip.meizu.com\n", ""));
        assertEquals(Reading.Status.ERROR, Hosts.parse(run(hosts.scan())).status());
        assertTrue(run(hosts.update(true)).ok());
        Files.createSymbolicLink(directory.resolve("owner"), directory);
        assertFalse(run(hosts.update(false)).ok());
        assertEquals(BASE, Files.readString(live));
    }

    @Test public void onlyTrustedDomainLiteralsAndNoSecurityOrLocationBackends() {
        for (String bad : List.of("x", "a.test\nb.test", "a.test'", "a.test;foo", "$(invalid).test")) {
            assertThrows(IOException.class, () -> new Hosts(List.of(bad), "", ""));
        }
        assertThrows(IOException.class, () -> new Hosts(List.of("a.test", "a.test"), "", ""));
        assertEquals(35, hosts.domains.size());
        for (String name : hosts.domains) {
            assertFalse(name.contains("safe") || name.contains("mshield") || name.contains("map.baidu")
                    || name.contains("findphone") || name.contains("api-push"));
        }
    }
}
