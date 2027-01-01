package org.enoch.snark.action.command;

import lombok.Getter;
import org.enoch.snark.db.entity.ColonyEntity;

import java.util.Objects;

@Getter
public class UpdateAnomalyStatusCommand extends AbstractCommand {
    private final ColonyEntity source;

    public UpdateAnomalyStatusCommand(ColonyEntity source) {
        this.source = Objects.requireNonNull(source, "source");
        hash("anomaly_status_" + source.cp);
    }
}
