package org.enoch.snark.instance.service;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.CommandContainer;
import org.enoch.snark.instance.si.module.anomaly.AnomalyFleetFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class AnomalyCoordinator {
    private static final Duration STATUS_GRACE = Duration.ofMinutes(1);
    private final Core core;
    private final AnomalyState state;
    private final AnomalyWorkflowStore workflows;
    private AbstractCommand active;
    private boolean refreshingDispatch;
    private boolean dispatchRefreshCompleted;

    public synchronized String step(ColonyEntity source, String ships, Duration pause, CommandContainer container,
                                    long ownerId) {
        Objects.requireNonNull(pause, "pause");
        Objects.requireNonNull(container, "container");
        if (ownerId <= 0) throw new IllegalArgumentException("Anomaly workflow owner must have a persisted ID");
        if (pause.isNegative()) throw new IllegalArgumentException("Anomaly pause cannot be negative");
        if (active != null) {
            if (active.notExecuted()) return "Waiting for anomaly command";
            if (active.getStatus().getStatus() != ExecutionStatus.SUCCESS) state.invalidate();
            if (active instanceof PrepareAnomalyCommand prepared
                    && active.getStatus().getStatus() == ExecutionStatus.SUCCESS) {
                var preparedWorkflow = workflows.read();
                if (!matchesPreparation(prepared, preparedWorkflow)) {
                    return "Anomaly workflow requires manual reconciliation: preparation result mismatch";
                }
                if ("DISCOVERED_PENDING".equals(preparedWorkflow.phase())) {
                    workflows.confirmPreparation(preparedWorkflow);
                } else if (!"READY".equals(preparedWorkflow.phase())) {
                    return "Anomaly workflow requires manual reconciliation: preparation phase mismatch";
                }
            }
            if (refreshingDispatch) {
                dispatchRefreshCompleted = active.getStatus().getStatus() == ExecutionStatus.SUCCESS;
                refreshingDispatch = false;
            }
            active = null;
        }

        var workflow = workflows.read();
        if (workflow != null) {
            if (workflow.ownerId() == null || workflow.ownerId() <= 0) {
                return "Anomaly workflow requires manual reconciliation: missing owner";
            }
            if (workflow.ownerId() != ownerId) {
                return "Waiting for anomaly workflow owner " + workflow.ownerId();
            }
            if (!"READY".equals(workflow.phase())) {
                if ("DISPATCHING".equals(workflow.phase()) && !dispatchRefreshCompleted
                        && source.cp != null && source.cp == workflow.sourceCp()) {
                    UpdateAnomalyStatusCommand command = new UpdateAnomalyStatusCommand(source);
                    if (!reserve(command, container)) return "Waiting for an idle command queue";
                    refreshingDispatch = true;
                    return "Anomaly status refresh queued; dispatch requires reconciliation";
                }
                return "Anomaly workflow requires manual reconciliation: " + workflow.phase();
            }
            if (source.cp == null || source.cp != workflow.sourceCp()) {
                return "Waiting for anomaly workflow source colony " + workflow.sourceCp();
            }
            AbstractCommand command = AnomalyFleetFactory.create(source, workflow);
            dispatchRefreshCompleted = false;
            workflows.markDispatching(workflow);
            if (!reserve(command, container)) {
                workflows.cancelDispatchReservation(workflow);
                return "Waiting for an idle command queue";
            }
            return "Anomaly fleet command queued";
        }

        dispatchRefreshCompleted = false;
        var snapshot = state.snapshot();
        Instant now = Instant.now();
        if (snapshot == null || source.cp == null || snapshot.sourceCp() != source.cp
                || isStale(snapshot, now, pause)) {
            return enqueue(new UpdateAnomalyStatusCommand(source), "Anomaly status command queued", container);
        }
        if (!snapshot.status().hasFreeSlot()) {
            if (Duration.between(snapshot.observedAt(), now).compareTo(pause) < 0) {
                return "Waiting for anomaly slot refresh";
            }
            return enqueue(new UpdateAnomalyStatusCommand(source), "Anomaly status command queued", container);
        }
        return enqueue(new PrepareAnomalyCommand(source, ships, ownerId), "Anomaly preparation command queued", container);
    }

    static boolean isStale(AnomalyState.Snapshot snapshot, Instant now, Duration pause) {
        Duration age = Duration.between(snapshot.observedAt(), now);
        return age.isNegative() || age.compareTo(pause.plus(STATUS_GRACE)) > 0;
    }

    private boolean matchesPreparation(PrepareAnomalyCommand command, AnomalyWorkflowStore.Workflow workflow) {
        return workflow != null && command.getSource().cp != null
                && workflow.sourceCp() == command.getSource().cp
                && Objects.equals(workflow.ownerId(), command.getOwnerId())
                && Objects.equals(workflow.ships(), command.getShips())
                && command.getMissionId() != null
                && command.getMissionId().equals(workflow.missionId());
    }

    private boolean reserve(AbstractCommand command, CommandContainer container) {
        active = command;
        if (container.pushIfIdle(core, command)) return true;
        active = null;
        return false;
    }

    private String enqueue(AbstractCommand command, String queuedState, CommandContainer container) {
        return reserve(command, container) ? queuedState : "Waiting for an idle command queue";
    }
}
