package io.github.mqmqgo.flymemod.privacy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs on the application worker. Scanning has no side effects, including on the journal. */
final class Protection {
    interface Device {
        Map<Rule, Reading> scan() throws IOException;
        void write(List<Change> changes, boolean restore) throws IOException;
    }

    interface Store {
        Map<Rule, Change> read() throws IOException;
        void write(Map<Rule, Change> saved) throws IOException;
    }

    record Snapshot(Map<Rule, Reading> readings, Map<Rule, Change> saved) {
        Snapshot {
            readings = Map.copyOf(readings);
            saved = Map.copyOf(saved);
        }

        Reading get(Rule rule) {
            return readings.getOrDefault(rule, Reading.error("未读取到状态"));
        }

        boolean canApply(Rule rule) {
            Reading reading = get(rule);
            Change previous = saved.get(rule);
            return reading.editable() && rule.validOriginal(reading.value())
                    && (previous == null || reading.matches(previous.original()));
        }

        boolean canRestore(Rule rule) {
            return saved.containsKey(rule) && get(rule).value() != null;
        }

        String status(Rule rule) {
            Reading reading = get(rule);
            Change previous = saved.get(rule);
            if (previous == null) return reading.text();
            if (reading.matches(previous.target())) return reading.text() + " · 本应用已处理";
            if (reading.matches(previous.original())) return reading.text() + " · 已回到原状态";
            return reading.text() + (reading.value() == null ? " · 保留恢复记录" : " · 已被其他设置修改");
        }
    }

    record Result(Snapshot snapshot, int verified, int preserved, List<Rule> unverified) {
        int failed() { return unverified.size(); }

        String message(boolean restore) {
            String result = (restore ? "已恢复并核对 " : "已应用并核对 ") + verified + " 项";
            if (preserved > 0) result += "，保留现状 " + preserved + " 项";
            if (failed() > 0) {
                String labels = unverified.stream().limit(3).map(Rule::title)
                        .collect(java.util.stream.Collectors.joining("、"));
                result += "。" + labels + (failed() > 3 ? "等 " + failed() + " 项" : "") + "未通过核对，请复查";
            }
            return result;
        }
    }

    private final Store store;
    private final Device device;

    Protection(Store store, Device device) {
        this.store = store;
        this.device = device;
    }

    Snapshot scan() throws IOException {
        return new Snapshot(device.scan(), store.read());
    }

    /**
     * Compare the preview with a fresh observation. A stale or unrecognized value must
     * not be silently overwritten. A failed/partial batch can be recovered on next launch.
     */
    Result apply(Snapshot preview, Set<Rule> selected, boolean restore, boolean removeCarrier)
            throws IOException {
        Snapshot current = scan();
        Map<Rule, Change> saved = new LinkedHashMap<>(current.saved());
        Map<Rule, Change> batch = new LinkedHashMap<>();
        int preserved = 0;
        List<Rule> failed = new ArrayList<>();
        for (Rule rule : selected) {
            Reading before = current.get(rule);
            if (!Rule.ALL.contains(rule) || !before.equals(preview.get(rule))
                    || !java.util.Objects.equals(saved.get(rule), preview.saved().get(rule))) {
                failed.add(rule);
                continue;
            }
            if (restore) {
                if (!current.canRestore(rule)) {
                    failed.add(rule);
                    continue;
                }
                Change original = saved.get(rule);
                if (before.matches(original.target())) {
                    batch.put(rule, original);
                } else {
                    // Explicitly reviewed: the user or another tool already changed this value.
                    saved.remove(rule);
                    preserved++;
                }
            } else {
                if (!current.canApply(rule)) {
                    failed.add(rule);
                    continue;
                }
                boolean remove = removeCarrier && rule.group() == Group.CARRIER;
                if (remove && !before.removable()) {
                    failed.add(rule);
                    continue;
                }
                String target = remove ? Rule.REMOVED : rule.target();
                Change next = new Change(rule, before.value(), target);
                saved.put(rule, next);
                batch.put(rule, next);
            }
        }
        if (!saved.equals(current.saved())) store.write(saved);
        Map<Rule, Reading> after = current.readings();
        if (!batch.isEmpty()) {
            device.write(List.copyOf(batch.values()), restore);
            after = device.scan();
        }
        int verified = 0;
        for (Change change : batch.values()) {
            Rule rule = change.rule();
            Reading check = after.get(rule);
            if (check != null && check.matches(change.to(restore))) {
                verified++;
                if (restore) saved.remove(rule);
            } else {
                failed.add(rule);
                // Only drop a pending record when the original state is positively verified.
                if (!restore && check != null && check.matches(change.original())) saved.remove(rule);
            }
        }
        if (!batch.isEmpty() && !saved.equals(store.read())) store.write(saved);
        return new Result(new Snapshot(after, saved), verified, preserved, List.copyOf(failed));
    }
}
