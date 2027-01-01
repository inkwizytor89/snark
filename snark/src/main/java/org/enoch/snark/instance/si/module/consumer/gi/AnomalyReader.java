package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;

public interface AnomalyReader {
    AnomalyStatus readStatus(ColonyEntity source);
    void requireUndispatchedMission(ColonyEntity source, String missionId, Planet target);
}
