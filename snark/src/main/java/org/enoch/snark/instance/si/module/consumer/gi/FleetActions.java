package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.instance.model.to.ShipsMap;

import java.time.LocalDateTime;

public interface FleetActions {
    ShipsMap selectShips(ShipsMap ships);
    boolean hasSelectedShips(ShipsMap ships);
    void next();
    void setSpeed(Long speed);
    void fixDoNotWorkingDefaults(SendCommand command);
    void setNewResources(SendCommand command);
    long parseDurationSeconds();
    LocalDateTime parseFleetVisited();
    LocalDateTime parseFleetBack();
    ExecutionIssue sendFleet(FleetEntity fleet);
}
