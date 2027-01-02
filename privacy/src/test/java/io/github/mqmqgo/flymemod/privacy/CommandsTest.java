package io.github.mqmqgo.flymemod.privacy;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class CommandsTest {
    private static Rule first(Rule.Kind kind) {
        return Rule.ALL.stream().filter(r -> r.kind() == kind).findFirst().orElseThrow();
    }

    private static Reading read(Rule rule, String raw) {
        return Commands.parse(rule, new RootShell.Output(0, raw));
    }

    @Test public void fixedRuleCatalogHasNoDuplicateOrUnrelatedActions() {
        Set<String> seen = new HashSet<>();
        for (Rule rule : Rule.ALL) {
            assertTrue(seen.add(rule.id()));
            assertFalse(rule.id().contains("verifier") || rule.id().contains("CLIPBOARD"));
            assertFalse(rule.id().contains("FindPhone"));
            if (rule.group().basic) {
                assertFalse(rule.key().equals("com.meizu.flyme.update"));
                assertNotEquals(Rule.Kind.APP_OP, rule.kind());
                assertNotEquals(Rule.Kind.HOST_FILE, rule.kind());
                assertNotEquals(Rule.Kind.LIST, rule.kind());
            }
        }
        assertEquals(37, seen.size());
    }

    @Test public void onlyReversibleValuesCanEnterShellCommands() {
        for (Rule rule : Rule.ALL) {
            for (String bad : new String[]{"x' & echo test", "a\nb", "$(id)", "a\0b", "foo|bar"}) {
                assertThrows(IllegalArgumentException.class, () -> new Change(rule, bad, rule.target()));
                assertThrows(IllegalArgumentException.class, () -> new Change(rule, "default", bad));
            }
        }
        Rule unknown = new Rule(Group.CARRIER, Rule.Kind.PACKAGE, "fake", "invalid", "");
        assertThrows(IllegalArgumentException.class, () -> new Change(unknown, "enabled", Rule.DISABLED));
    }

    @Test public void absentSettingIsDifferentFromExplicitEmptyValue() {
        Rule rule = first(Rule.Kind.LIST);
        assertEquals(Reading.Status.OPTIONAL, read(rule, "null").status());
        assertEquals(Reading.Status.PROTECTED, read(rule, "").status());
        assertEquals(Reading.Status.ERROR, read(rule, "not\nvalid").status());
        String command = Commands.update(new Change(rule, Rule.ABSENT, ""), true);
        assertTrue(command.contains("settings --user 0 delete global " + rule.key()));
        assertTrue(command.contains("[ \"$old\" = '' ]"));
        var original = "com.example.alpha,com.example.beta";
        String restore = Commands.update(new Change(rule, original, ""), true);
        assertTrue(restore.endsWith(" '" + original + "'"));
        assertFalse(restore.contains("delete"));
    }

    @Test public void errorsAreNotReportedAsProtected() {
        Rule toggle = first(Rule.Kind.SWITCH);
        assertEquals(Reading.Status.ERROR, read(toggle, "Error: not supported").status());
        assertEquals(Reading.Status.ERROR, read(toggle, "-1").status());
        assertEquals(Reading.Status.ERROR, read(toggle, "").status());
        assertEquals(Reading.Status.ERROR, Commands.parse(toggle, new RootShell.Output(1, "0")).status());
        assertTrue(read(toggle, "1").editable());
        assertEquals(Reading.Status.PROTECTED, read(toggle, "0").status());
    }

    @Test public void appOpsParseOnlyTheRequestedOperationAndRespectUidPolicies() {
        Rule rule = first(Rule.Kind.APP_OP);
        for (String mode : new String[]{"ignore", "deny", "foreground"}) {
            assertEquals(Reading.Status.PROTECTED, read(rule, rule.argument() + ": " + mode
                    + "; time=+1m4s ago; rejectTime=+2s ago").status());
        }
        assertEquals(Reading.Status.SKIPPED, read(rule, "Uid mode: RUN_IN_BACKGROUND: allow\n"
                + "RUN_IN_BACKGROUND: ignore").status());
        assertEquals(Reading.Status.ERROR, read(rule, "RUN_ANY_IN_BACKGROUND: ignore").status());
        assertTrue(read(rule, "No operations.\nDefault mode: allow").matches("allow"));
        assertTrue(read(rule, "RUN_IN_BACKGROUND: default").matches("default"));
        assertFalse(read(rule, "SecurityException: ignore").editable());
        assertTrue(Commands.update(new Change(rule, "default", "ignore"), true).endsWith(" default"));
    }

    @Test public void packageRecoveryDoesNotForceEnableOrReinstallOtherPackages() {
        for (Rule rule : Rule.ALL) {
            if (rule.kind() != Rule.Kind.PACKAGE && rule.kind() != Rule.Kind.SERVICE) continue;
            var edit = new Change(rule, "default", rule.target());
            String apply = Commands.update(edit, false);
            assertTrue(apply.contains("--user 0"));
            assertFalse(apply.contains("uninstall"));
            assertFalse(apply.contains("kill"));
            assertTrue(Commands.update(edit, true).startsWith("pm default-state --user 0 "));
            if (rule.group() == Group.CARRIER) {
                var removed = new Change(rule, "enabled", Rule.REMOVED);
                assertEquals("pm uninstall -k --user 0 " + rule.key(), Commands.update(removed, false));
                assertTrue(Commands.update(removed, true).contains("install-existing --user 0"));
                assertTrue(Commands.update(removed, true).endsWith("pm enable --user 0 " + rule.key()));
            } else {
                assertThrows(IllegalArgumentException.class, () -> new Change(rule, "enabled", Rule.REMOVED));
            }
        }
    }
}
