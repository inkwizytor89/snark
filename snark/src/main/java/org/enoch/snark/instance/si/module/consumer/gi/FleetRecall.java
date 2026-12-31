package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.action.command.SendCommand;

@FunctionalInterface
public interface FleetRecall {
    boolean recall(SendCommand command);
}
