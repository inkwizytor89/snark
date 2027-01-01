package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;

public interface AnomalyActions {
    AnomalyDiscovery scanAndDiscover(ColonyEntity source, GIUrl url);
    boolean wasActionAttempted();
}
