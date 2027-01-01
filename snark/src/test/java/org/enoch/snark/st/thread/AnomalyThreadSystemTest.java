package org.enoch.snark.st.thread;

import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.AnomalyFleetSendCommand;
import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.action.processor.CommandProcessor;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.service.AnomalyCoordinator;
import org.enoch.snark.instance.service.AnomalyState;
import org.enoch.snark.instance.service.AnomalyWorkflowStore;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.anomaly.AnomalyThread;
import org.enoch.snark.instance.si.module.consumer.CommandExecution;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyActions;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.snark.action.command.status.ExecutionIssue.ACTION_OUTCOME_UNKNOWN;
import static org.enoch.snark.action.command.status.ExecutionIssue.CONDITION_WONT_FIT;
import static org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
import static org.enoch.snark.action.command.status.ExecutionStatus.CRASHED;
import static org.enoch.snark.action.command.status.ExecutionStatus.FAILED;
import static org.enoch.snark.action.command.status.ExecutionStatus.SUCCESS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AnomalyThreadSystemTest extends ThreadSystemTest {
    @Autowired private AnomalyWorkflowStore workflows;
    @Autowired private AnomalyState state;
    @Autowired private CommandProcessor dispatcher;
    @Autowired private FleetRepository fleets;

    @AfterEach
    void clearAnomalyState() {
        state.invalidate();
    }

    @Test
    void uncertainDispatchRemainsBlockedAfterRestartAndStatusRefresh() {
        new CoordinateBuilder("p_1_100_4", colonies)
                .ships("explorer:5").resources("m1000 c1000 d1000").build();
        state.invalidate();
        AnomalyThread worker = worker(AnomalyThread.class, "anomaly", "1",
                Map.of("source", "p[1:100:4]", "ships", "explorer:1"));
        ReflectionTestUtils.setField(worker, "coordinator", new AnomalyCoordinator(core, state, workflows));

        BrowserActionSession browser = mock(BrowserActionSession.class);
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        AnomalyActions anomalyActions = mock(AnomalyActions.class);
        FleetActions fleetActions = mock(FleetActions.class);
        AtomicReference<BrowserActionAttempt> attempt = new AtomicReference<>();
        when(browser.beginCommand()).thenAnswer(invocation -> {
            var next = new BrowserActionAttempt();
            attempt.set(next);
            return next;
        });
        when(browser.url()).thenReturn(url);
        when(browser.anomalies()).thenReturn(reader);
        when(browser.anomalyActions()).thenReturn(anomalyActions);
        when(browser.fleets()).thenReturn(fleetActions);
        when(reader.readStatus(any())).thenReturn(new AnomalyStatus(0, 4), new AnomalyStatus(0, 4),
                new AnomalyStatus(1, 4));
        when(anomalyActions.scanAndDiscover(any(), any())).thenAnswer(invocation -> {
            assertThat(workflows.read().phase()).isEqualTo("SCANNING");
            attempt.get().mark("anomaly scan");
            attempt.get().mark("anomaly discovery");
            return new AnomalyDiscovery("42", new Planet(4, 155, 15));
        });
        when(url.openSendFleetView(any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(fleetActions.selectShips(any())).thenAnswer(invocation -> invocation.getArgument(0, ShipsMap.class));
        when(fleetActions.hasSelectedShips(any())).thenReturn(true);
        when(fleetActions.parseDurationSeconds()).thenReturn(10L);
        when(fleetActions.parseFleetVisited()).thenReturn(LocalDateTime.now().plusMinutes(1));
        when(fleetActions.parseFleetBack()).thenReturn(LocalDateTime.now().plusMinutes(2));
        when(fleetActions.sendFleet(any())).thenAnswer(invocation -> {
            assertThat(workflows.read().phase()).isEqualTo("DISPATCHING");
            attempt.get().mark("fleet dispatch");
            return NO_ISSUE;
        });

        step(worker);
        execute(browser, UpdateAnomalyStatusCommand.class, SUCCESS);
        step(worker);
        execute(browser, PrepareAnomalyCommand.class, SUCCESS);
        assertThat(workflows.read().phase()).isEqualTo("DISCOVERED_PENDING");
        step(worker);
        assertThat(workflows.read().phase()).isEqualTo("DISPATCHING");
        AnomalyFleetSendCommand dispatch = (AnomalyFleetSendCommand)
                execute(browser, AnomalyFleetSendCommand.class, CRASHED);
        assertThat(dispatch.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(dispatch.getAnomalyMissionId()).isEqualTo("42");
        assertThat(dispatch.getSource().cp).isEqualTo(workflows.read().sourceCp());
        assertThat(dispatch.getTarget().getPlanet()).isEqualTo(new Planet(4, 155, 15));
        assertThat(dispatch.getMission()).isEqualTo(Mission.ANOMALY);
        assertThat(dispatch.getShipsMap().entrySet()).isEqualTo(ShipsMap.parse("explorer:1").entrySet());
        assertThat(fleets.count()).isZero();

        ReflectionTestUtils.setField(worker, "coordinator", new AnomalyCoordinator(core, state, workflows));
        step(worker);
        execute(browser, UpdateAnomalyStatusCommand.class, SUCCESS);
        step(worker);
        assertThat(worker.getCurrentStateDescription()).contains("manual reconciliation");
        assertThat(workflows.read().phase()).isEqualTo("DISPATCHING");
        assertThat(queued()).isEmpty();
        step(worker);
        assertThat(queued()).isEmpty();
        assertThat(fleets.count()).isZero();
        verify(reader).requireUndispatchedMission(any(), eq("42"), eq(new Planet(4, 155, 15)));
        verify(fleetActions, times(1)).sendFleet(any());
    }

    @Test
    void failedDiscoveryAfterScanRemainsBlockedAfterCoordinatorRestart() {
        new CoordinateBuilder("p_1_100_4", colonies).ships("explorer:5").build();
        state.invalidate();
        AnomalyThread worker = worker(AnomalyThread.class, "anomaly", "1",
                Map.of("source", "p[1:100:4]", "ships", "explorer:1"));
        ReflectionTestUtils.setField(worker, "coordinator", new AnomalyCoordinator(core, state, workflows));

        BrowserActionSession browser = mock(BrowserActionSession.class);
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        AnomalyActions actions = mock(AnomalyActions.class);
        AtomicReference<BrowserActionAttempt> attempt = new AtomicReference<>();
        when(browser.beginCommand()).thenAnswer(invocation -> {
            var next = new BrowserActionAttempt();
            attempt.set(next);
            return next;
        });
        when(browser.url()).thenReturn(url);
        when(browser.anomalies()).thenReturn(reader);
        when(browser.anomalyActions()).thenReturn(actions);
        when(reader.readStatus(any())).thenReturn(new AnomalyStatus(0, 4));
        when(actions.wasActionAttempted()).thenAnswer(invocation -> attempt.get().wasAttempted());
        when(actions.scanAndDiscover(any(), any())).thenAnswer(invocation -> {
            assertThat(workflows.read().phase()).isEqualTo("SCANNING");
            attempt.get().mark("anomaly scan");
            attempt.get().mark("anomaly discovery");
            throw new IllegalStateException("Mission coordinates are missing");
        });

        step(worker);
        execute(browser, UpdateAnomalyStatusCommand.class, SUCCESS);
        step(worker);
        AbstractCommand preparation = execute(browser, PrepareAnomalyCommand.class, CRASHED);
        assertThat(preparation.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(preparation.getStatus().getReason()).contains("anomaly scan", "anomaly discovery");
        assertThat(workflows.read().phase()).isEqualTo("SCANNING");

        ReflectionTestUtils.setField(worker, "coordinator", new AnomalyCoordinator(core, state, workflows));
        step(worker);
        assertThat(worker.getCurrentStateDescription()).contains("manual reconciliation", "SCANNING");
        assertThat(workflows.read().phase()).isEqualTo("SCANNING");
        assertThat(queued()).isEmpty();
        verify(actions, times(1)).scanAndDiscover(any(), any());
    }

    @Test
    void insufficientShipsKeepDiscoveredMissionTrackedWithoutSendingPartialFleet() {
        new CoordinateBuilder("p_1_100_4", colonies).ships("explorer:1").build();
        state.invalidate();
        AnomalyThread worker = worker(AnomalyThread.class, "anomaly", "1",
                Map.of("source", "p[1:100:4]", "ships", "explorer:2"));
        ReflectionTestUtils.setField(worker, "coordinator", new AnomalyCoordinator(core, state, workflows));

        BrowserActionSession browser = mock(BrowserActionSession.class);
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        AnomalyActions actions = mock(AnomalyActions.class);
        FleetActions fleetActions = mock(FleetActions.class);
        when(browser.beginCommand()).thenAnswer(invocation -> new BrowserActionAttempt());
        when(browser.url()).thenReturn(url);
        when(browser.anomalies()).thenReturn(reader);
        when(browser.anomalyActions()).thenReturn(actions);
        when(browser.fleets()).thenReturn(fleetActions);
        when(reader.readStatus(any())).thenReturn(new AnomalyStatus(0, 4));
        when(actions.scanAndDiscover(any(), any())).thenReturn(new AnomalyDiscovery("42", new Planet(4, 155, 15)));
        when(url.openSendFleetView(any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(0));

        step(worker);
        execute(browser, UpdateAnomalyStatusCommand.class, SUCCESS);
        step(worker);
        execute(browser, PrepareAnomalyCommand.class, SUCCESS);
        step(worker);
        AbstractCommand dispatch = execute(browser, AnomalyFleetSendCommand.class, FAILED);
        assertThat(dispatch.getStatus().getIssue()).isEqualTo(CONDITION_WONT_FIT);
        assertThat(dispatch.getStatus().getReason()).contains("not available");
        assertThat(workflows.read().phase()).isEqualTo("DISPATCHING");
        assertThat(queued()).containsExactly(dispatch);
        step(worker);
        assertThat(queued()).containsExactly(dispatch);
        verify(fleetActions, never()).selectShips(any());
        verify(fleetActions, never()).sendFleet(any());
        verify(actions, times(1)).scanAndDiscover(any(), any());
        assertThat(fleets.count()).isZero();
    }

    private AbstractCommand execute(BrowserActionSession browser, Class<? extends AbstractCommand> type,
                                    org.enoch.snark.action.command.status.ExecutionStatus expected) {
        CommandDeque queue = simulator.getCommandDeque();
        AbstractCommand command = queue.pool();
        assertThat(command).isInstanceOf(type);
        try {
            CommandExecution.resolve(command, browser, dispatcher, queue);
            assertThat(command.getStatus().getStatus()).isEqualTo(expected);
            return command;
        } finally {
            queue.release();
        }
    }
}
