package org.enoch.snark.instance.si.module.consumer.gi;

import java.util.Objects;

public final class BrowserActionAttempt {
    private String action;
    private String latestAction;

    public void mark(String action) {
        Objects.requireNonNull(action, "action");
        if (action.isBlank()) {
            throw new IllegalArgumentException("Browser action must be named");
        }
        if (this.action == null) {
            this.action = action;
        }
        latestAction = action;
    }

    public boolean wasAttempted() {
        return action != null;
    }

    public String action() {
        return action;
    }

    public String latestAction() {
        return latestAction;
    }
}
