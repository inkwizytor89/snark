package org.enoch.snark.instance.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.AnomalyFleetSendCommand;
import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.action.processor.*;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.CommandContainer;
import org.enoch.snark.instance.si.module.consumer.CommandExecution;
import org.enoch.snark.instance.si.module.consumer.gi.*;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnomalyWorkflowIntegrationTest {
    @Test
    void preparationFailureAfterDiscoveryBlocksDispatchEvenAfterRestart() {
        CacheEntryRepository cache = mock(CacheEntryRepository.class);
        AtomicReference<String> stored = new AtomicReference<>();
        when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenAnswer(invocation -> stored.get());
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(1));
            return null;
        }).when(cache).setValue(eq(AnomalyWorkflowStore.CACHE_KEY), anyString());
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        AnomalyWorkflowStore store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);
        AnomalyState state = new AnomalyState();
        state.update(12, new AnomalyStatus(0, 4));
        CommandDeque queue = new CommandDeque();
        Core core = mock(Core.class);
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        var coordinator = new AnomalyCoordinator(core, state, store);
        var container = new CommandContainer();
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;

        coordinator.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L);
        var command = (PrepareAnomalyCommand) queue.pool();
        var attempt = new BrowserActionAttempt();
        CommandExecution.resolve(command, attempt, () -> {
            store.begin(12, "explorer:1", 1L);
            attempt.mark("anomaly scan");
            store.discovered(12, "explorer:1", 1L, new AnomalyDiscovery("42", new Planet(4, 155, 15)));
            command.discovered("42");
            return ExecutionIssue.NO_ISSUE;
        }, () -> {
            assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.IN_PROGRESS);
            throw new IllegalStateException("session close failed");
        }, queue);
        queue.release();

        assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ExecutionIssue.ACTION_OUTCOME_UNKNOWN);
        assertThat(store.read().phase()).isEqualTo("DISCOVERED_PENDING");
        assertThat(coordinator.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L))
                .contains("manual reconciliation");
        var restarted = new AnomalyCoordinator(core, state,
                new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions));
        assertThat(restarted.step(source, "explorer:1", Duration.ofSeconds(10), new CommandContainer(), 1L))
                .contains("manual reconciliation");
        assertThat(queue.isEmpty()).isTrue();
        assertThat(store.read().phase()).isEqualTo("DISCOVERED_PENDING");
    }

    @Test
    void retriesOnlyFailuresBeforeTheScanAction() {
        for (boolean actionAttempted : new boolean[]{false, true}) {
            CacheEntryRepository cache = mock(CacheEntryRepository.class);
            AtomicReference<String> stored = new AtomicReference<>();
            when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenAnswer(invocation -> stored.get());
            doAnswer(invocation -> {
                stored.set(invocation.getArgument(1));
                return null;
            }).when(cache).setValue(eq(AnomalyWorkflowStore.CACHE_KEY), anyString());
            PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
            when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
            AnomalyWorkflowStore store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);
            var processor = new PrepareAnomalyProcessor(new AnomalyState(), store);
            ColonyEntity source = new ColonyEntity();
            source.cp = 12;
            GIUrl url = mock(GIUrl.class);
            AnomalyReader reader = mock(AnomalyReader.class);
            when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4));
            AnomalyActions actions = mock(AnomalyActions.class);
            BrowserActionAttempt attempt = new BrowserActionAttempt();
            when(actions.wasActionAttempted()).thenAnswer(invocation -> attempt.wasAttempted());
            when(actions.scanAndDiscover(source, url)).thenAnswer(invocation -> {
                if (actionAttempted) attempt.mark("anomaly scan");
                throw new IllegalStateException("scanner failed");
            });
            CommandDeque queue = new CommandDeque();
            var command = new PrepareAnomalyCommand(source, "explorer:1", 1L);

            CommandExecution.resolve(command, attempt, () -> processor.execute(url, reader, actions, command),
                    () -> {}, queue);

            if (actionAttempted) {
                assertThat(store.read().phase()).isEqualTo("SCANNING");
                assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.CRASHED);
                assertThat(command.getStatus().getIssue()).isEqualTo(ExecutionIssue.ACTION_OUTCOME_UNKNOWN);
                assertThat(queue.isEmpty()).isTrue();
            } else {
                assertThat(store.read()).isNull();
                assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.FAILED);
                assertThat(queue.peek()).containsExactly(command);
            }
        }
    }

    @Test
    void discoveryWithUnreadableTargetRemainsBlockedAfterRestart() {
        CacheEntryRepository cache = mock(CacheEntryRepository.class);
        AtomicReference<String> stored = new AtomicReference<>();
        when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenAnswer(invocation -> stored.get());
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(1));
            return null;
        }).when(cache).setValue(eq(AnomalyWorkflowStore.CACHE_KEY), anyString());
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        AnomalyWorkflowStore store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);
        AnomalyState state = new AnomalyState();
        state.update(12, new AnomalyStatus(0, 4));
        CommandDeque queue = new CommandDeque();
        Core core = mock(Core.class);
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        var coordinator = new AnomalyCoordinator(core, state, store);
        var container = new CommandContainer();
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4));
        AnomalyActions actions = mock(AnomalyActions.class);
        BrowserActionAttempt attempt = new BrowserActionAttempt();
        when(actions.wasActionAttempted()).thenAnswer(invocation -> attempt.wasAttempted());
        when(actions.scanAndDiscover(source, url)).thenAnswer(invocation -> {
            attempt.mark("anomaly scan");
            attempt.mark("anomaly discovery");
            throw new IllegalStateException("Mission coordinates are missing");
        });

        coordinator.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L);
        var command = (PrepareAnomalyCommand) queue.pool();
        var processor = new PrepareAnomalyProcessor(state, store);
        CommandExecution.resolve(command, attempt, () -> processor.execute(url, reader, actions, command),
                () -> {}, queue);
        queue.release();

        assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ExecutionIssue.ACTION_OUTCOME_UNKNOWN);
        assertThat(command.getStatus().getReason()).contains("anomaly scan", "anomaly discovery");
        assertThat(store.read().phase()).isEqualTo("SCANNING");
        assertThat(queue.isEmpty()).isTrue();
        var restarted = new AnomalyCoordinator(core, new AnomalyState(),
                new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions));
        assertThat(restarted.step(source, "explorer:1", Duration.ofSeconds(10), new CommandContainer(), 1L))
                .contains("manual reconciliation").contains("SCANNING");
        assertThat(queue.isEmpty()).isTrue();
        verify(actions, times(1)).scanAndDiscover(source, url);
        verify(core, times(1)).pushIfIdle(any());
    }

    @Test
    void schedulesStatusDiscoveryFleetAndRefreshThenBlocksForReconciliation() {
        CacheEntryRepository cache = mock(CacheEntryRepository.class);
        AtomicReference<String> stored = new AtomicReference<>();
        when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenAnswer(invocation -> stored.get());
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(1));
            return null;
        }).when(cache).setValue(eq(AnomalyWorkflowStore.CACHE_KEY), anyString());
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        AnomalyWorkflowStore store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);
        AnomalyState state = new AnomalyState();
        CommandDeque queue = new CommandDeque();
        Core core = mock(Core.class);
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        AnomalyCoordinator coordinator = new AnomalyCoordinator(core, state, store);
        CommandContainer container = new CommandContainer();

        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        source.galaxy = 1;
        source.system = 2;
        source.position = 3;
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4), new AnomalyStatus(0, 4),
                new AnomalyStatus(1, 4));
        AnomalyActions anomalyActions = mock(AnomalyActions.class);
        when(anomalyActions.scanAndDiscover(source, url))
                .thenReturn(new AnomalyDiscovery("42", new Planet(4, 155, 15)));
        FleetActions fleets = mock(FleetActions.class);
        FleetSendProcessor fleetProcessor = mock(FleetSendProcessor.class);
        BrowserActionSession session = mock(BrowserActionSession.class);
        AtomicReference<BrowserActionAttempt> attempt = new AtomicReference<>();
        when(session.beginCommand()).thenAnswer(invocation -> {
            BrowserActionAttempt current = new BrowserActionAttempt();
            attempt.set(current);
            return current;
        });
        when(fleetProcessor.execute(eq(url), eq(fleets), any())).thenAnswer(invocation -> {
            attempt.get().mark("fleet dispatch");
            return ExecutionIssue.ACTION_OUTCOME_UNKNOWN;
        });
        when(session.url()).thenReturn(url);
        when(session.anomalies()).thenReturn(reader);
        when(session.anomalyActions()).thenReturn(anomalyActions);
        when(session.fleets()).thenReturn(fleets);
        CommandProcessor dispatcher = new CommandProcessor(mock(BuildProcessor.class),
                mock(OpenPageProcessor.class), mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class),
                mock(EmpireProcessor.class), mock(ReadMessageProcessor.class), mock(RecallProcessor.class),
                mock(SendMessageToPlayerProcessor.class), mock(UpdateFleetEventsProcessor.class),
                mock(UpdateResearchProcessor.class), fleetProcessor, new UpdateAnomalyStatusProcessor(state),
                new PrepareAnomalyProcessor(state, store));

        coordinator.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L);
        assertThat(container.peek()).containsExactly(queue.peek().getFirst());
        execute(queue, session, dispatcher, UpdateAnomalyStatusCommand.class);
        coordinator.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L);
        assertThat(container.peek()).contains(queue.peek().getFirst());
        execute(queue, session, dispatcher, PrepareAnomalyCommand.class);
        assertThat(store.read().phase()).isEqualTo("DISCOVERED_PENDING");
        assertThat(store.read().ownerId()).isEqualTo(1L);
        var unrelated = new OpenPageCommand(org.enoch.common.type.UrlComponent.OVERVIEW, source);
        assertThat(queue.pushIfIdle(unrelated)).isTrue();
        assertThat(coordinator.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L))
                .contains("idle");
        assertThat(store.read().phase()).isEqualTo("READY");
        assertThat(queue.pool()).isSameAs(unrelated);
        queue.release();
        var restarted = new AnomalyCoordinator(core, state,
                new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions));
        CommandContainer other = new CommandContainer();
        assertThat(restarted.step(source, "explorer:5", Duration.ofSeconds(10), other, 2L))
                .contains("owner 1");
        assertThat(queue.isEmpty()).isTrue();
        container = new CommandContainer();
        restarted.step(source, "explorer:9", Duration.ofSeconds(10), container, 1L);
        assertThat(store.read().phase()).isEqualTo("DISPATCHING");
        assertThat(queue.peek().getFirst()).isInstanceOfSatisfying(AnomalyFleetSendCommand.class,
                fleet -> assertThat(fleet.getShipsMap()).containsEntry(org.enoch.common.type.Ship.explorer, 1L));
        assertThat(container.peek()).contains(queue.peek().getFirst());
        AbstractCommand dispatch = queue.pool();
        assertThat(dispatch).isInstanceOf(AnomalyFleetSendCommand.class);
        CommandExecution.resolve(dispatch, session, dispatcher, queue);
        queue.release();
        assertThat(dispatch.getStatus().getStatus()).isEqualTo(ExecutionStatus.CRASHED);
        assertThat(dispatch.getStatus().getIssue()).isEqualTo(ExecutionIssue.ACTION_OUTCOME_UNKNOWN);
        assertThat(queue.isEmpty()).isTrue();
        verify(reader).requireUndispatchedMission(eq(source), eq("42"), eq(new Planet(4, 155, 15)));
        AnomalyState restartedState = new AnomalyState();
        restarted = new AnomalyCoordinator(core, restartedState,
                new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions));
        dispatcher = new CommandProcessor(mock(BuildProcessor.class),
                mock(OpenPageProcessor.class), mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class),
                mock(EmpireProcessor.class), mock(ReadMessageProcessor.class), mock(RecallProcessor.class),
                mock(SendMessageToPlayerProcessor.class), mock(UpdateFleetEventsProcessor.class),
                mock(UpdateResearchProcessor.class), fleetProcessor, new UpdateAnomalyStatusProcessor(restartedState),
                new PrepareAnomalyProcessor(restartedState, store));
        container = new CommandContainer();
        restarted.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L);
        assertThat(container.peek()).contains(queue.peek().getFirst());
        execute(queue, session, dispatcher, UpdateAnomalyStatusCommand.class);
        assertThat(restartedState.snapshot().status()).isEqualTo(new AnomalyStatus(1, 4));
        assertThat(restarted.step(source, "explorer:1", Duration.ofSeconds(10), container, 1L))
                .contains("manual reconciliation");
        assertThat(store.read().phase()).isEqualTo("DISPATCHING");
        assertThat(queue.isEmpty()).isTrue();
        verify(fleetProcessor, times(1)).execute(eq(url), eq(fleets), any());
    }

    private static void execute(CommandDeque queue, BrowserActionSession session, CommandProcessor dispatcher,
                                Class<? extends AbstractCommand> expected) {
        AbstractCommand command = queue.pool();
        assertThat(command).isInstanceOf(expected);
        try {
            CommandExecution.resolve(command, session, dispatcher, queue);
            assertThat(command.getStatus().getStatus())
                    .isEqualTo(org.enoch.snark.action.command.status.ExecutionStatus.SUCCESS);
        } finally {
            queue.release();
        }
    }
}
