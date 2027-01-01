package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;

public interface BrowserReadSession {
    GIUrl url();
    ColonyReader colonies();
    EmpireReader empire();
    EventFleetReader eventFleets();
    MessageReader messageReader();
    HighScoreReader highScores();
    AnomalyReader anomalies();
}
