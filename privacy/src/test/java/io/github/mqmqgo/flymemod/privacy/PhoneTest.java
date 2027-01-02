package io.github.mqmqgo.flymemod.privacy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhoneTest {
    private final List<List<String>> calls = new ArrayList<>();
    private final List<Boolean> global = new ArrayList<>();
    private String hostsStatus = "private\noff";
    private boolean owner = true;
    private boolean pending;
    private boolean hideCarriers;
    private final Phone.Packages packages = new Phone.Packages() {
        public void checkUser() throws IOException {
            if (!owner) throw new IOException("non-owner");
        }
        public Reading inspect(Rule rule) {
            if (pending && rule.equals(Rule.DIAGNOSTIC)) return Reading.done(Rule.DISABLED, "disabled");
            if (hideCarriers && rule.group() == Group.CARRIER) return Reading.skip("not visible");
            if (rule.key().equals("com.meizu.location")) return Reading.skip("not installed");
            if (rule.kind() == Rule.Kind.APP_OP) return null;
            return PackageStates.enabled(0, true, rule.group() == Group.CARRIER);
        }
    };

    private Phone phone() throws IOException {
        return new Phone(packages, (commands, master, timeout) -> {
            calls.add(commands);
            global.add(master);
            List<RootShell.Output> results = new ArrayList<>();
            for (String command : commands) {
                String value;
                if (command.endsWith("inspect_hosts")) value = hostsStatus;
                else if (command.startsWith("cmd appops get")) value = "No operations.\nDefault mode: allow";
                else if (command.startsWith("pidof ")) value = "12345";
                else if (command.startsWith("all=$(pm list packages")) value = "removed";
                else value = command.contains("whitelist") ? "com.android.settings" : "1";
                results.add(new RootShell.Output(0, value));
            }
            return results;
        }, new Hosts(List.of("example.test"), "# audit", "# write"));
    }

    @Test public void readOnlySingleBatchExcludesUnsupportedPackages() throws Exception {
        Map<Rule, Reading> scan = phone().scan();
        assertEquals(Rule.ALL.size(), scan.size());
        assertEquals(1, calls.size());
        assertEquals(List.of(false), global);
        for (String command : calls.get(0)) {
            assertTrue(command, command.startsWith("settings --user 0 get ")
                    || command.startsWith("cmd appops get --user 0 ") || command.endsWith("inspect_hosts"));
            assertFalse(command.contains("com.meizu.location") || command.contains("write"));
        }
        assertTrue(scan.get(Rule.HOST).matches("off"));
    }

    @Test public void uidAndSystemPackageGuardsAreNotOptional() throws Exception {
        owner = false;
        assertThrows(IOException.class, () -> phone().scan());
        assertThrows(IOException.class, () -> phone().write(List.of(new Change(Rule.HOST, "off", "on")), false));
        assertTrue(calls.isEmpty());
        assertTrue(PackageStates.enabled(0, true, true).removable());
        assertTrue(PackageStates.enabled(1, true, true).matches("enabled"));
        assertFalse(PackageStates.enabled(0, false, false).editable());
        for (int mode : new int[]{2, 3, 4, 5}) assertFalse(PackageStates.enabled(mode, false, true).editable());
    }

    @Test public void bootOnlyMountsInVerifiedNamespaceWhenUnoccupied() throws Exception {
        phone().remountAtBoot();
        assertEquals(List.of(false, true), global);
        assertEquals(1, calls.get(1).size());
        assertTrue(calls.get(1).get(0).endsWith("attach_hosts"));
        for (String state : Set.of("global\non", "private\noccupied", "private\nchanged", "unexpected")) {
            calls.clear();
            hostsStatus = state;
            phone().remountAtBoot();
            assertEquals(1, calls.size());
            assertTrue(calls.get(0).get(0).endsWith("inspect_hosts"));
        }
    }

    @Test public void removedCarrierIsRecoverableEvenIfThePackageQueryIsFiltered() throws Exception {
        hideCarriers = true;
        Map<Rule, Reading> state = phone().scan();
        for (Rule rule : Rule.ALL) {
            if (rule.group() == Group.CARRIER) assertTrue(state.get(rule).matches(Rule.REMOVED));
        }
    }

    @Test public void processSurvivingDisableIsFlaggedWithoutChangingRecoveryValue() throws Exception {
        pending = true;
        Reading value = phone().scan().get(Rule.DIAGNOSTIC);
        assertTrue(value.matches(Rule.DISABLED));
        assertFalse(value.editable());
        assertEquals(Reading.Status.PENDING_RESTART, value.status());
    }

    @Test public void commandsAreNotRetriedWhenRootConnectionIsLost() throws Exception {
        Phone unreliable = new Phone(packages, (commands, master, timeout) -> {
            calls.add(commands);
            throw new IOException("lost connection");
        }, new Hosts(List.of("example.test"), "", ""));
        assertThrows(IOException.class, () -> unreliable.write(
                List.of(new Change(Rule.ALL.get(0), "1", "0")), false));
        assertEquals(1, calls.size());
        assertTrue(calls.get(0).get(0).contains(" put system meizu_data_collection "));
    }
}
