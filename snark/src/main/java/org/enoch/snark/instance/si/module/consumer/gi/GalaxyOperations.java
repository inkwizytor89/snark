package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.util.List;
import java.util.Map;

public interface GalaxyOperations {
    void updateGalaxy(SystemView system, List<TargetEntity> targets);
    void takeAction(Map<Planet, Boolean> positions, Mission mission);
}
