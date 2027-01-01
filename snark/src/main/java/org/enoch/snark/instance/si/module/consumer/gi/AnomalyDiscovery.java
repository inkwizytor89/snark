package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.model.to.Planet;

import java.util.Objects;

public record AnomalyDiscovery(String missionId, Planet target) {
    public AnomalyDiscovery {
        if (missionId == null || !missionId.matches("\\d+")) {
            throw new IllegalArgumentException("Invalid anomaly mission identifier");
        }
        Objects.requireNonNull(target, "target");
        if (target.galaxy == null || target.galaxy < 1 || target.system == null || target.system < 1
                || target.system > 499 || target.position == null || target.position < 1 || target.position > 15) {
            throw new IllegalArgumentException("Invalid anomaly coordinates");
        }
    }
}
