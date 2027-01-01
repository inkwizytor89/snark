package org.enoch.snark.action.processor;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.instance.service.AnomalyState;
import org.enoch.snark.instance.service.AnomalyWorkflowStore;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyActions;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.enoch.snark.instance.si.module.anomaly.AnomalyDefinition;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PrepareAnomalyProcessor {
    private final AnomalyState state;
    private final AnomalyWorkflowStore workflows;

    public ExecutionIssue execute(GIUrl url, AnomalyReader reader, AnomalyActions actions,
                                  PrepareAnomalyCommand command) {
        var source = command.getSource();
        if (source.cp == null) throw new IllegalArgumentException("Anomaly source colony has no cp");
        AnomalyDefinition.parseShips(command.getShips());
        state.invalidate();
        url.openOrion(source, GIUrl.OrionTab.MISSIONS);
        var status = reader.readStatus(source);
        state.update(source.cp, status);
        if (!status.hasFreeSlot()) return ExecutionIssue.CONDITION_WONT_FIT;
        workflows.begin(source.cp, command.getShips(), command.getOwnerId());
        state.invalidate();
        final AnomalyDiscovery discovery;
        try {
            discovery = actions.scanAndDiscover(source, url);
        } catch (RuntimeException | Error failure) {
            try {
                if (!actions.wasActionAttempted()) {
                    workflows.cancelBeforeScan(source.cp, command.getShips(), command.getOwnerId());
                }
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        workflows.discovered(source.cp, command.getShips(), command.getOwnerId(), discovery);
        command.discovered(discovery.missionId());
        return ExecutionIssue.NO_ISSUE;
    }
}
