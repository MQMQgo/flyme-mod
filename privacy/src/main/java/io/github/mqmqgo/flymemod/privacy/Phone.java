package io.github.mqmqgo.flymemod.privacy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exact PackageManager states locally, with a single read-only su batch for privileged values. */
final class Phone implements Protection.Device {
    interface Packages {
        void checkUser() throws IOException;
        Reading inspect(Rule rule);
    }

    private final Packages packages;
    private final RootShell.Runner root;
    private final Hosts hosts;
    private boolean master;

    Phone(Packages packages, RootShell.Runner root, Hosts hosts) {
        this.packages = packages;
        this.root = root;
        this.hosts = hosts;
    }

    @Override public Map<Rule, Reading> scan() throws IOException {
        packages.checkUser();
        Map<Rule, Reading> states = new LinkedHashMap<>();
        Map<Rule, String> reads = new LinkedHashMap<>();
        for (Rule rule : Rule.ALL) {
            switch (rule.kind()) {
                case PACKAGE, SERVICE, APP_OP -> {
                    Reading result = packages.inspect(rule);
                    if (result == null) reads.put(rule, Commands.query(rule));
                    else {
                        states.put(rule, result);
                        // Some builds hide removed system packages from app-level queries.
                        if (rule.group() == Group.CARRIER && result.status() == Reading.Status.SKIPPED) {
                            reads.put(rule, Commands.checkRemoved(rule));
                        } else if (rule.equals(Rule.DIAGNOSTIC)
                                && result.status() == Reading.Status.PROTECTED) {
                            reads.put(rule, "pidof " + rule.key());
                        }
                    }
                }
                case SWITCH, LIST -> reads.put(rule, Commands.query(rule));
                case HOST_FILE -> reads.put(rule, hosts.scan());
            }
        }
        List<RootShell.Output> results = root.run(List.copyOf(reads.values()), false, 35);
        int index = 0;
        for (Rule rule : reads.keySet()) {
            RootShell.Output output = results.get(index++);
            if (rule.group() == Group.CARRIER) {
                if (output.ok() && output.body().equals("removed")) {
                    states.put(rule, Reading.done(Rule.REMOVED, "机主用户已移除"));
                }
            } else if (rule.kind() == Rule.Kind.PACKAGE) {
                // A persistent diagnostic process can outlive a successful package disable.
                if (output.ok() && output.body().matches("[0-9]+( +[0-9]+)*")) {
                    states.put(rule, new Reading(Reading.Status.PENDING_RESTART, states.get(rule).value(),
                            "已停用，进程仍在运行。请重启后复查", false));
                }
            } else if (rule.equals(Rule.HOST)) {
                master = output.body().startsWith("private\n");
                states.put(rule, Hosts.parse(output));
            } else {
                states.put(rule, Commands.parse(rule, output));
            }
        }
        return states;
    }

    @Override public void write(List<Change> changes, boolean restore) throws IOException {
        packages.checkUser();
        List<String> edits = new ArrayList<>();
        boolean editHosts = false;
        for (Change change : changes) {
            if (change.rule().equals(Rule.HOST)) editHosts = true;
            else edits.add(Commands.update(change, restore));
        }
        // A completed shell is not evidence of success. Protection reads every value back.
        if (!edits.isEmpty()) root.run(edits, false, 35);
        if (editHosts) changeHosts(restore, 12);
    }

    private void changeHosts(boolean restore, int timeout) throws IOException {
        RootShell.Output result = root.run(List.of(hosts.update(restore)), master, timeout).get(0);
        if (!result.ok()) throw new IOException("Hosts 操作失败，请检查全局挂载权限或其他拦截工具后重新扫描");
    }

    /** Only the user-selected temporary Hosts overlay needs to be recreated at boot. */
    void remountAtBoot() throws IOException {
        packages.checkUser();
        RootShell.Output state = root.run(List.of(hosts.scan()), false, 3).get(0);
        if (!Hosts.parse(state).matches("off")) return;
        master = state.body().startsWith("private\n");
        changeHosts(false, 4);
    }
}
