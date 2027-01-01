package org.enoch.snark.instance.service;

import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.CommandContainer;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AnomalyCoordinatorTest {
    private static final Duration PAUSE = Duration.ofSeconds(10);
    private final Core core = mock(Core.class);
    private final AnomalyState state = new AnomalyState();
    private final AnomalyWorkflowStore store = mock(AnomalyWorkflowStore.class);
    private final AnomalyCoordinator coordinator = new AnomalyCoordinator(core, state, store);
    private final CommandContainer container = new CommandContainer();
    private final ColonyEntity source = source();

    @Test
    void treatsStatusAsStaleAfterPauseAndGraceOrWhenClockMovesBackwards() {
        Instant observed = Instant.parse("2027-01-01T00:00:00Z");
        var snapshot = new AnomalyState.Snapshot(12, new AnomalyStatus(0, 4), observed);

        assertThat(AnomalyCoordinator.isStale(snapshot, observed.plusSeconds(70), PAUSE)).isFalse();
        assertThat(AnomalyCoordinator.isStale(snapshot, observed.plusSeconds(70).plusNanos(1), PAUSE)).isTrue();
        assertThat(AnomalyCoordinator.isStale(snapshot, observed.minusNanos(1), PAUSE)).isTrue();
        assertThat(AnomalyCoordinator.isStale(snapshot, observed.plusSeconds(100), Duration.ofMinutes(1)))
                .isFalse();
    }

    @Test
    void staleFreeStatusRefreshesBeforePreparingAndRetriesBusyQueue() {
        AnomalyState staleState = mock(AnomalyState.class);
        when(staleState.snapshot()).thenReturn(new AnomalyState.Snapshot(12, new AnomalyStatus(0, 4),
                Instant.now().minusSeconds(71)));
        var staleCoordinator = new AnomalyCoordinator(core, staleState, store);
        when(core.pushIfIdle(any())).thenReturn(false, true);

        assertThat(staleCoordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("idle");
        assertThat(staleCoordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("status command queued");
        AbstractCommand refresh = captured();
        assertThat(refresh).isInstanceOf(UpdateAnomalyStatusCommand.class);
        verify(core, times(2)).pushIfIdle(any());
        when(staleState.snapshot()).thenReturn(new AnomalyState.Snapshot(12, new AnomalyStatus(0, 4),
                Instant.now()));
        refresh.getStatus().setSuccess();
        assertThat(staleCoordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("preparation command queued");
        assertThat(captured()).isInstanceOf(PrepareAnomalyCommand.class);
    }

    @Test
    void rejectsNegativePauseBeforeScheduling() {
        assertThatThrownBy(() -> coordinator.step(source, "explorer:1", Duration.ofSeconds(-1), container, 1L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pause");
        verifyNoInteractions(core, store);
    }

    @Test
    void refreshesThenPreparesAndDoesNotOverlapCommands() {
        when(core.pushIfIdle(any())).thenReturn(true);
        coordinator.step(source, "explorer:1", PAUSE, container, 1L);
        AbstractCommand status = captured();
        assertThat(status).isInstanceOf(UpdateAnomalyStatusCommand.class);
        status.getStatus().setStatus(ExecutionStatus.IN_PROGRESS);
        coordinator.step(source, "explorer:1", PAUSE, container, 1L);
        verify(core, times(1)).pushIfIdle(any());

        state.update(12, new AnomalyStatus(0, 4));
        status.getStatus().setSuccess();
        coordinator.step(source, "explorer:1", PAUSE, container, 1L);
        assertThat(captured()).isInstanceOf(PrepareAnomalyCommand.class);
        verify(core, times(2)).pushIfIdle(any());
    }

    @Test
    void fullStatusRefreshesAgainAndBusyQueueIsNotTreatedAsEnqueued() {
        AnomalyState fullState = mock(AnomalyState.class);
        when(fullState.snapshot()).thenReturn(new AnomalyState.Snapshot(12, new AnomalyStatus(4, 4),
                Instant.now().minusSeconds(10)));
        var fullCoordinator = new AnomalyCoordinator(core, fullState, store);
        when(core.pushIfIdle(any())).thenReturn(false, true);
        fullCoordinator.step(source, "explorer:1", PAUSE, container, 1L);
        fullCoordinator.step(source, "explorer:1", PAUSE, container, 1L);
        AbstractCommand command = captured();
        assertThat(command).isInstanceOf(UpdateAnomalyStatusCommand.class);
        command.getStatus().setSuccess();
        fullCoordinator.step(source, "explorer:1", PAUSE, container, 1L);
        assertThat(captured()).isInstanceOf(UpdateAnomalyStatusCommand.class);
        verify(core, times(3)).pushIfIdle(any());
    }

    @Test
    void fullStatusWaitsForEachThreadsPauseBeforeAnotherRefresh() {
        state.update(12, new AnomalyStatus(4, 4));
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("Waiting for anomaly slot refresh");
        assertThat(coordinator.step(source, "explorer:1", Duration.ofMinutes(1), new CommandContainer(), 2L))
                .contains("Waiting for anomaly slot refresh");
        verify(core, never()).pushIfIdle(any());
    }

    @Test
    void reservesDiscoveredMissionBeforeQueueAndBlocksAfterDispatch() {
        var discovered = workflow("READY");
        when(store.read()).thenReturn(discovered, workflow("DISPATCHING"));
        when(core.pushIfIdle(any())).thenReturn(true);
        coordinator.step(source, "ignored", PAUSE, container, 1L);
        var command = (FleetSendCommand) captured();
        assertThat(command.getMission()).isEqualTo(Mission.ANOMALY);
        var order = inOrder(store, core);
        order.verify(store).read();
        order.verify(store).markDispatching(discovered);
        order.verify(core).pushIfIdle(command);
        command.getStatus().setSuccess();
        assertThat(coordinator.step(source, "ignored", PAUSE, container, 1L)).contains("status refresh queued");
        var refresh = captured();
        assertThat(refresh).isInstanceOf(UpdateAnomalyStatusCommand.class);
        refresh.getStatus().setSuccess();
        assertThat(coordinator.step(source, "ignored", PAUSE, container, 1L)).contains("manual reconciliation");
        verify(core, times(2)).pushIfIdle(any());
    }

    @Test
    void onlyTheWorkflowOwnerCanScheduleDispatchOrItsRefresh() {
        when(store.read()).thenReturn(workflow("READY"));
        when(core.pushIfIdle(any())).thenReturn(true);
        CommandContainer other = new CommandContainer();
        assertThat(coordinator.step(source, "explorer:5", PAUSE, other, 2L)).contains("owner 1");
        verify(core, never()).pushIfIdle(any());
        verify(store, never()).markDispatching(any());

        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("fleet command queued");
        AbstractCommand fleet = captured();
        assertThat(container.peek()).containsExactly(fleet);
        assertThat(other.peek()).isEmpty();
        fleet.getStatus().setSuccess();
        when(store.read()).thenReturn(workflow("DISPATCHING"));
        assertThat(coordinator.step(source, "explorer:5", PAUSE, other, 2L)).contains("owner 1");
        verify(core, times(1)).pushIfIdle(any());
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("status refresh queued");
        assertThat(container.peek()).contains(captured());
        assertThat(other.peek()).isEmpty();
    }

    @Test
    void legacyWorkflowWithoutOwnerRequiresManualReconciliation() {
        when(store.read()).thenReturn(new AnomalyWorkflowStore.Workflow("DISCOVERED",
                12, "explorer:1", "42", 4, 155, 15, null));
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("manual reconciliation").contains("missing owner");
        verify(core, never()).pushIfIdle(any());
        verify(store, never()).markDispatching(any());
    }

    @Test
    void legacyDiscoveredWorkflowWithOwnerIsNotAssumedToBeSuccessfullyPrepared() {
        when(store.read()).thenReturn(workflow("DISCOVERED"));
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("manual reconciliation").contains("DISCOVERED");
        verify(core, never()).pushIfIdle(any());
        verify(store, never()).markDispatching(any());
    }

    @Test
    void rejectsSuccessfulPreparationWhenPersistedMissionDoesNotMatch() {
        state.update(12, new AnomalyStatus(0, 4));
        when(core.pushIfIdle(any())).thenReturn(true);
        coordinator.step(source, "explorer:1", PAUSE, container, 1L);
        var command = (PrepareAnomalyCommand) captured();
        command.discovered("99");
        command.getStatus().setSuccess();
        when(store.read()).thenReturn(workflow("DISCOVERED_PENDING"));

        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("manual reconciliation").contains("mismatch");
        verify(store, never()).confirmPreparation(any());
        verify(core, times(1)).pushIfIdle(any());
    }

    @Test
    void cancelsReservationOnlyWhenQueueRejectedTheCommand() {
        var discovered = workflow("READY");
        when(store.read()).thenReturn(discovered);
        when(core.pushIfIdle(any())).thenReturn(false);
        assertThat(coordinator.step(source, "ignored", PAUSE, container, 1L)).contains("idle");
        verify(store).markDispatching(discovered);
        verify(store).cancelDispatchReservation(discovered);
    }

    @Test
    void queueFailureKeepsTheReservationAndDoesNotRiskAnotherDispatch() {
        var discovered = workflow("READY");
        when(store.read()).thenReturn(discovered);
        when(core.pushIfIdle(any())).thenThrow(new IllegalStateException("queue failure"));

        assertThatThrownBy(() -> coordinator.step(source, "ignored", PAUSE, container, 1L))
                .isInstanceOf(IllegalStateException.class).hasMessage("queue failure");
        verify(store).markDispatching(discovered);
        verify(store, never()).cancelDispatchReservation(any());
        assertThat(container.peek()).hasSize(1);
        assertThat(coordinator.step(source, "ignored", PAUSE, new CommandContainer(), 2L))
                .contains("Waiting for anomaly command");
        verify(core, times(1)).pushIfIdle(any());
    }

    @Test
    void delayedRetryRemainsTrackedAndBlocksNewAnomalyCommands() {
        CommandDeque queue = new CommandDeque();
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        coordinator.step(source, "explorer:1", PAUSE, container, 1L);
        AbstractCommand command = queue.pool();
        command.getStatus().setStatus(ExecutionStatus.FAILED);
        queue.pushFailed(command);
        queue.release();

        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("Waiting for anomaly command");
        assertThat(container.peek()).containsExactly(command);
        assertThat(queue.peek()).containsExactly(command);
        verify(core, times(1)).pushIfIdle(any());
    }

    @Test
    void unresolvedScanningAndDispatchBlockAllNewCommands() {
        when(store.read()).thenReturn(workflow("SCANNING"), workflow("UNKNOWN"));
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("SCANNING");
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("UNKNOWN");
        verify(core, never()).pushIfIdle(any());
    }

    @Test
    void multipleThreadsShareOneInFlightCommand() throws Exception {
        CommandDeque queue = new CommandDeque();
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return coordinator.step(source, "explorer:1", PAUSE, container, 1L);
            });
            var second = executor.submit(() -> {
                start.await();
                return coordinator.step(source, "explorer:1", PAUSE, new CommandContainer(), 2L);
            });
            start.countDown();
            assertThat(first.get()).isNotBlank();
            assertThat(second.get()).isNotBlank();
            assertThat(queue.peek()).hasSize(1);
            verify(core, times(1)).pushIfIdle(any());
        }
    }

    @Test
    void rejectedPostDispatchRefreshCanBeQueuedLater() {
        when(store.read()).thenReturn(workflow("DISPATCHING"));
        when(core.pushIfIdle(any())).thenReturn(false, true);
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("idle");
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L)).contains("status refresh queued");
        verify(core, times(2)).pushIfIdle(any());
    }

    @Test
    void uncertainFleetAndFailedRefreshNeverScheduleAnotherDispatch() {
        when(store.read()).thenReturn(workflow("READY"), workflow("DISPATCHING"));
        when(core.pushIfIdle(any())).thenReturn(true);
        coordinator.step(source, "explorer:1", PAUSE, container, 1L);
        AbstractCommand fleet = captured();
        fleet.getStatus().setIssue(ExecutionIssue.ACTION_OUTCOME_UNKNOWN);
        fleet.getStatus().setStatus(ExecutionStatus.CRASHED);

        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("status refresh queued").contains("reconciliation");
        AbstractCommand refresh = captured();
        assertThat(refresh).isInstanceOf(UpdateAnomalyStatusCommand.class);
        refresh.getStatus().setStatus(ExecutionStatus.CRASHED);
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("status refresh queued");
        captured().getStatus().setSuccess();
        assertThat(coordinator.step(source, "explorer:1", PAUSE, container, 1L))
                .contains("manual reconciliation");
        verify(store, times(1)).markDispatching(any());
        verify(store, never()).cancelDispatchReservation(any());
        verify(core, times(3)).pushIfIdle(any());
    }

    private AbstractCommand captured() {
        ArgumentCaptor<AbstractCommand> captor = ArgumentCaptor.forClass(AbstractCommand.class);
        verify(core, atLeastOnce()).pushIfIdle(captor.capture());
        return captor.getValue();
    }

    private static AnomalyWorkflowStore.Workflow workflow(String phase) {
        return new AnomalyWorkflowStore.Workflow(phase, 12, "explorer:1", "42", 4, 155, 15, 1L);
    }

    private static ColonyEntity source() {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 12;
        colony.galaxy = 1;
        colony.system = 2;
        colony.position = 3;
        return colony;
    }
}
