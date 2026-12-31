package org.enoch.snark.action.processor;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.UpdateFleetEventsCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.consumer.gi.EventContentGIR;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetReader;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;

import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;

@RequiredArgsConstructor
@Component
@Scope("prototype")
public class UpdateFleetEventsProcessor {

    private final ColonyRepository colonyRepository;

    public ExecutionIssue execute(Wd wd, UpdateFleetEventsCommand command) {
        return execute(wd.url(), () -> new EventContentGIR(wd).readEventFleet(), command);
    }

    public ExecutionIssue execute(GIUrl url, EventFleetReader reader, UpdateFleetEventsCommand command) {
        ColonyEntity colony = url.openComponent(FLEETDISPATCH, null);
        colonyRepository.save(colony);

        List<EventFleet> eventFleetList = reader.readEventFleet();
        if (eventFleetList == null) {
            return ExecutionIssue.OTHER;
        }
        Navigator.getInstance().informAboutEventFleets(eventFleetList);
        return ExecutionIssue.NO_ISSUE;
    }

    @Override
    public String toString() {
        return "UpdateFleetEventsCommand";
    }
}
