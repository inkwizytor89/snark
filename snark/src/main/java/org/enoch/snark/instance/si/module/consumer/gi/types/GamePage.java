package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;

public interface GamePage {
    String baseUrl();
    void navigate(String url);
    String fleetSlots();
    void updateResources(ColonyEntity colony);
    void updateResourcesProducers(ColonyEntity colony);
    void updateFacilities(ColonyEntity colony);
    void updateLifeform(ColonyEntity colony);
    void updateFleet(ColonyEntity colony);
    void updateDefence(ColonyEntity colony);
    void updateResearch(PlayerEntity player);
    void updateQueue(ColonyEntity colony, String queueType);
}
