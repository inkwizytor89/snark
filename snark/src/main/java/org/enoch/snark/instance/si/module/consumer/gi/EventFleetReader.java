package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.model.to.EventFleet;

import java.util.List;

@FunctionalInterface
public interface EventFleetReader {
    List<EventFleet> readEventFleet();
}
