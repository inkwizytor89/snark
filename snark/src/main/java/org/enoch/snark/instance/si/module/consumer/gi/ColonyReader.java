package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;

import java.util.List;

@FunctionalInterface
public interface ColonyReader {
    List<ColonyEntity> loadPlanetList();
}
