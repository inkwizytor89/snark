package org.enoch.snark.action.command;

import lombok.Getter;

@Getter
public class AnomalyFleetSendCommand extends FleetSendCommand {
    private final String anomalyMissionId;

    public AnomalyFleetSendCommand(String anomalyMissionId) {
        if (anomalyMissionId == null || !anomalyMissionId.matches("\\d+")) {
            throw new IllegalArgumentException("Invalid anomaly mission identifier");
        }
        this.anomalyMissionId = anomalyMissionId;
    }
}
