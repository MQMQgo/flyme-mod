package io.github.mqmqgo.flymemod.privacy;

/** Unknown results can never be treated as a successful check or used as a backup. */
record Reading(Status status, String value, String text, boolean removable) {
    enum Status { AVAILABLE, PROTECTED, PENDING_RESTART, OPTIONAL, SKIPPED, ERROR }

    static Reading open(String value, String text) {
        return new Reading(Status.AVAILABLE, value, text, false);
    }

    static Reading done(String value, String text) {
        return new Reading(Status.PROTECTED, value, text, false);
    }

    static Reading skip(String reason) {
        return new Reading(Status.SKIPPED, null, reason, false);
    }

    static Reading error(String reason) {
        return new Reading(Status.ERROR, null, reason, false);
    }

    boolean editable() {
        return status == Status.AVAILABLE || status == Status.OPTIONAL;
    }

    boolean matches(String expected) {
        return value != null && value.equals(expected);
    }
}
