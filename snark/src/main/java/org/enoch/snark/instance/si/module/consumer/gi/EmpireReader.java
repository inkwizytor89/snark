package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import java.util.List;
import java.util.Map;

public interface EmpireReader {
    EmpireSnapshot loadEmpire();

    record EmpireSnapshot(List<ColonyEntity> colonies, Map<String, Long> research) {
    }
}
