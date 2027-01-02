package io.github.mqmqgo.flymemod.privacy;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProtectionTest {
    private static final Rule REPORT = Rule.ALL.get(0);
    private static final Rule NEXT = Rule.ALL.get(1);
    private static final Rule PACKAGE = Rule.ALL.stream().filter(r -> r.group() == Group.CARRIER).findFirst().get();

    private final Map<Rule, Reading> system = new LinkedHashMap<>();
    private final Map<Rule, Change> log = new LinkedHashMap<>();
    private boolean refuseBackup, interrupt, skipNext;
    private int writes, commits;
    private final Protection app = new Protection(new Protection.Store() {
        public Map<Rule, Change> read() { return Map.copyOf(log); }
        public void write(Map<Rule, Change> pending) throws IOException {
            if (refuseBackup) throw new IOException("storage error");
            commits++;
            log.clear();
            log.putAll(pending);
        }
    }, new Protection.Device() {
        public Map<Rule, Reading> scan() { return Map.copyOf(system); }
        public void write(List<Change> changes, boolean restore) throws IOException {
            writes++;
            for (Change change : changes) {
                assertEquals(change, log.get(change.rule()));
                assertTrue(system.get(change.rule()).matches(change.from(restore)));
                if (skipNext && change.rule().equals(NEXT)) continue;
                system.put(change.rule(), restore ? Reading.open(change.original(), "open")
                        : Reading.done(change.target(), "done"));
                if (interrupt) throw new IOException("power interrupted");
            }
        }
    });

    @Test public void readOnlyEvenWithPriorStateAndUnknownResults() throws Exception {
        log.put(REPORT, new Change(REPORT, "1", "0"));
        system.put(REPORT, Reading.error("unreadable"));
        assertFalse(app.scan().canRestore(REPORT));
        assertFalse(app.scan().canApply(REPORT));
        assertEquals(0, commits);
        assertEquals(0, writes);
        assertTrue(log.containsKey(REPORT));
    }

    @Test public void noWriteWithoutDurableBackup() throws Exception {
        system.put(REPORT, Reading.open("1", ""));
        refuseBackup = true;
        assertThrows(IOException.class, () -> app.apply(app.scan(), Set.of(REPORT), false, false));
        assertEquals(0, writes);
        assertTrue(system.get(REPORT).matches("1"));
    }

    @Test public void existingRestrictionsStayUntouched() throws Exception {
        system.put(NEXT, Reading.done("0", "user preference"));
        system.put(REPORT, Reading.open("1", "on"));
        var applied = app.apply(app.scan(), Set.of(REPORT, NEXT), false, false);
        assertEquals(1, applied.verified());
        assertEquals(Set.of(REPORT), log.keySet());
        var again = app.apply(app.scan(), Set.of(REPORT), false, false);
        assertEquals(0, again.verified());
        assertEquals(1, writes);
        var restored = app.apply(again.snapshot(), Set.of(REPORT), true, false);
        assertEquals(1, restored.verified());
        assertTrue(log.isEmpty());
        assertTrue(system.get(REPORT).matches("1"));
        assertTrue(system.get(NEXT).matches("0"));
    }

    @Test public void readBackCatchesSilentFailureAndKeepsFailedRestoration() throws Exception {
        system.put(NEXT, Reading.open("1", ""));
        system.put(REPORT, Reading.open("1", ""));
        skipNext = true;
        var applied = app.apply(app.scan(), Set.of(NEXT, REPORT), false, false);
        assertEquals(1, applied.failed());
        assertTrue(applied.message(false).contains(NEXT.title()));
        assertEquals(1, applied.verified());
        assertEquals(Set.of(REPORT), log.keySet());
        skipNext = false;
        app.apply(app.scan(), Set.of(NEXT), false, false);
        skipNext = true;
        var restored = app.apply(app.scan(), Set.of(NEXT, REPORT), true, false);
        assertEquals(1, restored.failed());
        assertTrue(restored.message(true).contains(NEXT.title()));
        assertEquals(1, restored.verified());
        assertEquals(Set.of(NEXT), log.keySet());
    }

    @Test public void interruptedBatchCanBeRecoveredWithoutReplayingMutations() throws Exception {
        system.put(REPORT, Reading.open("1", ""));
        system.put(NEXT, Reading.open("1", ""));
        interrupt = true;
        assertThrows(IOException.class, () -> app.apply(app.scan(), Set.of(REPORT, NEXT), false, false));
        assertEquals(1, writes);
        assertEquals(2, log.size());
        interrupt = false;
        var restored = app.apply(app.scan(), Set.of(REPORT, NEXT), true, false);
        assertEquals(1, restored.verified());
        assertEquals(1, restored.preserved());
        assertEquals(2, writes);
        assertTrue(log.isEmpty());
        assertTrue(system.get(REPORT).matches("1") && system.get(NEXT).matches("1"));
    }

    @Test public void stalePreviewCannotOverwriteEditsMadeDuringReview() throws Exception {
        system.put(REPORT, Reading.open("1", ""));
        var preview = app.scan();
        system.put(REPORT, Reading.done("0", ""));
        assertEquals(1, app.apply(preview, Set.of(REPORT), false, false).failed());
        assertEquals(0, writes);
        assertEquals(0, commits);
    }

    @Test public void restorationRespectsInterveningManualChanges() throws Exception {
        log.put(PACKAGE, new Change(PACKAGE, "default", "disabled-user"));
        system.put(PACKAGE, Reading.open("enabled", ""));
        assertFalse(app.scan().canApply(PACKAGE));
        assertEquals(1, app.apply(app.scan(), Set.of(PACKAGE), true, false).preserved());
        assertTrue(system.get(PACKAGE).matches("enabled"));
        assertTrue(log.isEmpty());
        assertEquals(0, writes);
    }

    @Test public void onlyExplicitlyEligibleCarrierPackagesMayBeRemoved() throws Exception {
        system.put(PACKAGE, Reading.open("enabled", ""));
        assertEquals(1, app.apply(app.scan(), Set.of(PACKAGE), false, true).failed());
        assertEquals(0, writes);
        system.put(PACKAGE, new Reading(Reading.Status.AVAILABLE, "enabled", "", true));
        app.apply(app.scan(), Set.of(PACKAGE), false, true);
        assertTrue(system.get(PACKAGE).matches(Rule.REMOVED));
        app.apply(app.scan(), Set.of(PACKAGE), true, false);
        assertTrue(system.get(PACKAGE).matches("enabled"));
    }
}
