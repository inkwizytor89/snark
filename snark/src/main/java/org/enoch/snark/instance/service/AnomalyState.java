package org.enoch.snark.instance.service;

import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;

@Component
public class AnomalyState {
    private volatile Snapshot snapshot;

    public Snapshot snapshot() {
        return snapshot;
    }

    public void update(int sourceCp, AnomalyStatus status) {
        snapshot = new Snapshot(sourceCp, Objects.requireNonNull(status, "status"), Instant.now());
    }

    public void invalidate() {
        snapshot = null;
    }

    public record Snapshot(int sourceCp, AnomalyStatus status, Instant observedAt) {
    }
}
