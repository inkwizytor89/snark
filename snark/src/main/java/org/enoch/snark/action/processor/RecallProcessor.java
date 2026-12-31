package org.enoch.snark.action.processor;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.RecallCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.instance.si.module.consumer.gi.EventContentGIR;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.FleetRecall;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;

@RequiredArgsConstructor
@Component
@Scope("prototype")
public class RecallProcessor{

    private final UpdateFleetEventsProcessor updateFleetEventsProcessor;
    private final ColonyRepository colonyRepository;

    public ExecutionIssue execute(Wd wd, RecallCommand command) {
        return execute(wd.url(), promise -> new EventContentGIR(wd).recall(promise),
                () -> new EventContentGIR(wd).readEventFleet(), command);
    }

    public ExecutionIssue execute(GIUrl url, FleetRecall recallAction, EventFleetReader events, RecallCommand command) {
        ColonyEntity colony = url.openComponent(FLEETDISPATCH, null);
        colonyRepository.save(colony);

        boolean recall = recallAction.recall(command.plan);
        ExecutionIssue refresh = updateFleetEventsProcessor.execute(url, events, null);
        return recall ? refresh : ExecutionIssue.OTHER;
    }

    @Override
    public String toString() {
        return  RecallProcessor.class.getSimpleName() + " " + "promise to sprint" ;
    }
}
