package io.github.mqmqgo.flymemod.privacy;

/** Original state is recorded before the first write and never replaced by subsequent scans. */
record Change(Rule rule, String original, String target) {
    Change {
        if (!Rule.ALL.contains(rule) || !rule.validOriginal(original) || !rule.validTarget(target)) {
            throw new IllegalArgumentException("无效的恢复记录");
        }
    }

    String from(boolean undo) { return undo ? target : original; }
    String to(boolean undo) { return undo ? original : target; }
}
