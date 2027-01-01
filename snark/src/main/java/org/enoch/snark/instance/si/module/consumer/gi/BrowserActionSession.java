package org.enoch.snark.instance.si.module.consumer.gi;

public interface BrowserActionSession extends BrowserReadSession {
    BrowserActionAttempt beginCommand();
    void requireActiveCommand();
    void endCommand();
    TechnologyActions technologies();
    MessageActions messages();
    FleetActions fleets();
    FleetRecall recalls();
    GalaxyOperations galaxy();
    AnomalyActions anomalyActions();
}
