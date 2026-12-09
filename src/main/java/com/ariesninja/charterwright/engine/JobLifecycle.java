package com.ariesninja.charterwright.engine;

/**
 * Execution lifecycle states for a queued build job.
 */
public enum JobLifecycle {
    PENDING,
    RUNNING,
    PAUSED,
    COMPLETED,
    CANCELLED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED || this == FAILED;
    }
}
