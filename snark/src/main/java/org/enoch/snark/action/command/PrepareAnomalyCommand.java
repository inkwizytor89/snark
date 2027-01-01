package org.enoch.snark.action.command;

import lombok.Getter;
import org.enoch.snark.db.entity.ColonyEntity;

import java.util.Objects;

@Getter
public class PrepareAnomalyCommand extends AbstractCommand {
    private final ColonyEntity source;
    private final String ships;
    private final long ownerId;
    private volatile String missionId;

    public PrepareAnomalyCommand(ColonyEntity source, String ships, long ownerId) {
        this.source = Objects.requireNonNull(source, "source");
        this.ships = Objects.requireNonNull(ships, "ships");
        if (ownerId <= 0) throw new IllegalArgumentException("Anomaly workflow owner must have a persisted ID");
        this.ownerId = ownerId;
        hash("anomaly_prepare_" + source.cp);
    }

    public void discovered(String missionId) {
        this.missionId = Objects.requireNonNull(missionId, "missionId");
    }
}
