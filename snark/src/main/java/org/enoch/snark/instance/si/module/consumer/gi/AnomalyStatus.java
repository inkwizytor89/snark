package org.enoch.snark.instance.si.module.consumer.gi;

public record AnomalyStatus(int occupied, int limit) {
    public AnomalyStatus {
        if (occupied < 0 || limit < 0 || occupied > limit) {
            throw new IllegalArgumentException("Invalid anomaly mission counts");
        }
    }

    public boolean hasFreeSlot() {
        return occupied < limit;
    }
}
