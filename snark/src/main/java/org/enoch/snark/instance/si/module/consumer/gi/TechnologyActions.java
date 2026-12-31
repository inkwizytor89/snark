package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.si.module.building.BuildRequirements;

public interface TechnologyActions {
    boolean upgradeBuilding(BuildRequirements requirements);
    Resources findTechnologyCosts(String technologyName);
    Long updateQueue(ColonyEntity colony, String queueType);
}
