package org.enoch.snark.action.processor;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.instance.service.AnomalyState;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UpdateAnomalyStatusProcessor {
    private final AnomalyState state;

    public ExecutionIssue execute(GIUrl url, AnomalyReader reader, UpdateAnomalyStatusCommand command) {
        state.invalidate();
        url.openOrion(command.getSource(), GIUrl.OrionTab.MISSIONS);
        var status = reader.readStatus(command.getSource());
        state.update(command.getSource().cp, status);
        return ExecutionIssue.NO_ISSUE;
    }
}
