package org.enoch.snark.instance.si.module.anomaly;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.service.AnomalyCoordinator;
import org.enoch.snark.instance.service.AnomalyState;
import org.enoch.snark.instance.service.AnomalyWorkflowStore;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.CommandContainer;
import org.enoch.snark.instance.si.module.ThreadIterationDriver;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.enoch.common.type.UrlComponent;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.UpdateAnomalyStatusCommand;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.action.processor.UpdateAnomalyStatusProcessor;
import org.enoch.snark.instance.si.module.consumer.CommandExecution;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AnomalyThreadTest {
    @Test
    void tracksCommandsInTheOwningContainerWithoutEnqueuingTwice() {
        Core core = mock(Core.class);
        CommandDeque queue = new CommandDeque();
        when(core.isDequeReady()).thenReturn(true);
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        AnomalyState state = new AnomalyState();
        AnomalyCoordinator coordinator = new AnomalyCoordinator(core, state, mock(AnomalyWorkflowStore.class));
        ExpressionService expressions = mock(ExpressionService.class);
        ColonyEntity colony = colony();
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony)));
        AnomalyThread thread = thread(core, expressions, coordinator);
        thread.getThreadEntity().commandLimit = "1";
        CommandContainer container = (CommandContainer) ReflectionTestUtils.getField(thread, "container");

        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).hasSize(1);
        var status = queue.peek().getFirst();
        assertThat(status).isInstanceOf(UpdateAnomalyStatusCommand.class);
        assertThat(container.peek()).containsExactly(status);
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).containsExactly(status);

        assertThat(queue.pool()).isSameAs(status);
        state.update(12, new AnomalyStatus(0, 4));
        status.getStatus().setSuccess();
        queue.release();
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).hasSize(1);
        assertThat(queue.peek().getFirst()).isInstanceOf(PrepareAnomalyCommand.class);
        assertThat(container.peek()).contains(status, queue.peek().getFirst());
        verify(core, times(2)).pushIfIdle(any());
        verify(core, never()).push(any());
    }

    @Test
    void fullSlotsAndFailedRefreshBlockPreparationUntilAFreeStatusIsRead() {
        Core core = mock(Core.class);
        CommandDeque queue = new CommandDeque();
        when(core.isDequeReady()).thenReturn(true);
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        AnomalyState state = new AnomalyState();
        ReflectionTestUtils.setField(state, "snapshot",
                new AnomalyState.Snapshot(12, new AnomalyStatus(4, 4), Instant.now().minusSeconds(11)));
        AnomalyCoordinator coordinator = new AnomalyCoordinator(core, state, mock(AnomalyWorkflowStore.class));
        ExpressionService expressions = mock(ExpressionService.class);
        ColonyEntity colony = colony();
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony)));
        AnomalyThread thread = thread(core, expressions, coordinator);
        thread.getThreadEntity().commandLimit = "1";
        CommandContainer container = (CommandContainer) ReflectionTestUtils.getField(thread, "container");
        GIUrl url = mock(GIUrl.class);
        AnomalyReader reader = mock(AnomalyReader.class);
        when(reader.readStatus(colony)).thenThrow(new IllegalStateException("status unavailable"))
                .thenThrow(new IllegalStateException("status unavailable"))
                .thenReturn(new AnomalyStatus(3, 4));
        UpdateAnomalyStatusProcessor processor = new UpdateAnomalyStatusProcessor(state);

        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        var refresh = (UpdateAnomalyStatusCommand) queue.pool();
        CommandExecution.resolve(refresh, new BrowserActionAttempt(),
                () -> processor.execute(url, reader, refresh), () -> {}, queue);
        queue.release();
        assertThat(state.snapshot()).isNull();
        assertThat(queue.peek()).containsExactly(refresh);
        ThreadIterationDriver.execute(thread);
        assertThat(container.peek()).containsExactly(refresh);
        assertThat(queue.peek()).containsExactly(refresh);

        queue.waiting.clear();
        queue.waiting.put(LocalDateTime.now().minusSeconds(1), refresh);
        assertThat(queue.pool()).isSameAs(refresh);
        CommandExecution.resolve(refresh, new BrowserActionAttempt(),
                () -> processor.execute(url, reader, refresh), () -> {}, queue);
        queue.release();
        assertThat(refresh.getStatus().getStatus()).isEqualTo(ExecutionStatus.CRASHED);
        assertThat(queue.isEmpty()).isTrue();

        ThreadIterationDriver.execute(thread);
        var replacement = (UpdateAnomalyStatusCommand) queue.pool();
        assertThat(replacement).isNotSameAs(refresh);
        CommandExecution.resolve(replacement, new BrowserActionAttempt(),
                () -> processor.execute(url, reader, replacement), () -> {}, queue);
        queue.release();
        assertThat(state.snapshot().status()).isEqualTo(new AnomalyStatus(3, 4));

        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).hasSize(1);
        assertThat(queue.peek().getFirst()).isInstanceOf(PrepareAnomalyCommand.class);
        assertThat(container.peek()).contains(replacement, queue.peek().getFirst());
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).hasSize(1);
        verify(reader, times(3)).readStatus(colony);
        verify(core, times(3)).pushIfIdle(any());
        verify(core, never()).push(any());
    }

    @Test
    void delegatesConfiguredSourceAndShipsToTheCoordinator() {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        ColonyEntity colony = colony();
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony)));
        when(core.isDequeReady()).thenReturn(true);
        when(coordinator.step(eq(colony), eq("explorer:1"), eq(Duration.ofSeconds(10)), any(), eq(1L)))
                .thenReturn("Anomaly status command queued");

        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        verify(coordinator).step(eq(colony), eq("explorer:1"), eq(Duration.ofSeconds(10)), any(), eq(1L));
        assertThat(thread.getCurrentStateDescription()).isEqualTo("Anomaly status command queued");
    }

    @Test
    void doesNotEnqueueWhenLimitIsZeroOrSourceIsAmbiguous() {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        when(core.isDequeReady()).thenReturn(true);
        thread.getThreadEntity().commandLimit = "0";
        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        verifyNoInteractions(coordinator);

        thread.getThreadEntity().commandLimit = "1";
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of());
        assertThatThrownBy(() -> ThreadIterationDriver.execute(thread))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("exactly one owned colony");
        verifyNoInteractions(coordinator);
    }

    @Test
    void passesTheConfiguredPauseToTheCoordinator() {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        thread.getThreadEntity().pause = "2M";
        ColonyEntity colony = colony();
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony)));
        when(core.isDequeReady()).thenReturn(true);
        when(coordinator.step(eq(colony), eq("explorer:1"), eq(Duration.ofMinutes(2)), any(), eq(1L))).thenReturn("Waiting");

        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        verify(coordinator).step(eq(colony), eq("explorer:1"), eq(Duration.ofMinutes(2)), any(), eq(1L));
    }

    @Test
    void rejectsUnpersistedThreadBeforeScheduling() {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        thread.getThreadEntity().id = null;
        when(core.isDequeReady()).thenReturn(true);
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony())));

        ThreadIterationDriver.start(thread);
        assertThatThrownBy(() -> ThreadIterationDriver.execute(thread))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("persisted ID");
        verifyNoInteractions(coordinator);
    }

    @Test
    void rejectsMultipleUnownedAndUnaddressableSourcesBeforeScheduling() {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        when(core.isDequeReady()).thenReturn(true);
        ColonyEntity withoutCp = colony();
        withoutCp.cp = null;
        ThreadIterationDriver.start(thread);

        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(
                List.of(new PlanetData(colony()), new PlanetData(colony())),
                List.of(new PlanetData(new TargetEntity(new Planet(1, 2, 3)))),
                List.of(new PlanetData(withoutCp)));
        assertThatThrownBy(() -> ThreadIterationDriver.execute(thread))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("exactly one owned colony");
        assertThatThrownBy(() -> ThreadIterationDriver.execute(thread))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("exactly one owned colony");
        assertThatThrownBy(() -> ThreadIterationDriver.execute(thread))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no cp");
        verifyNoInteractions(coordinator);
    }

    @Test
    void startAppliesModuleValuesBeforeThreadOverrides() {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        ConfigRepository configs = (ConfigRepository) ReflectionTestUtils.getField(thread, "configRepository");
        ConfigEntity moduleSource = new ConfigEntity();
        moduleSource.key = "source";
        moduleSource.value = "p[2:3:4]";
        ConfigEntity moduleShips = new ConfigEntity();
        moduleShips.key = "ships";
        moduleShips.value = "explorer:5";
        when(configs.findByThread_Module_NameAndThread_Name("test", "main"))
                .thenReturn(List.of(moduleSource, moduleShips));
        thread.getThreadEntity().configs.removeIf(config -> config.key.equals("source"));
        ColonyEntity colony = colony();
        when(core.isDequeReady()).thenReturn(true);
        when(expressions.evaluateCoordinates("p[2:3:4]")).thenReturn(List.of(new PlanetData(colony)));
        when(coordinator.step(eq(colony), eq("explorer:1"), any(), any(), eq(1L))).thenReturn("Waiting");

        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        verify(coordinator).step(eq(colony), eq("explorer:1"), any(), any(), eq(1L));
    }

    @Test
    void waitsForQueuedExecutingAndDelayedWorkBeforeSchedulingWithoutLosingIt() {
        Core core = mock(Core.class);
        CommandDeque queue = new CommandDeque();
        when(core.isDequeReady()).thenReturn(true);
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        AnomalyCoordinator coordinator = new AnomalyCoordinator(core, new AnomalyState(), mock(AnomalyWorkflowStore.class));
        ExpressionService expressions = mock(ExpressionService.class);
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony())));
        AnomalyThread thread = thread(core, expressions, coordinator);
        thread.getThreadEntity().commandLimit = "1";
        CommandContainer container = (CommandContainer) ReflectionTestUtils.getField(thread, "container");
        OpenPageCommand other = new OpenPageCommand(UrlComponent.OVERVIEW, colony());
        queue.push(other);

        ThreadIterationDriver.start(thread);
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).containsExactly(other);
        assertThat(container.peek()).isEmpty();
        assertThat(queue.pool()).isSameAs(other);

        ThreadIterationDriver.execute(thread);
        assertThat(container.peek()).isEmpty();
        other.getStatus().setStatus(ExecutionStatus.FAILED);
        queue.pushFailed(other);
        queue.release();
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).containsExactly(other);
        assertThat(container.peek()).isEmpty();

        queue.waiting.clear();
        queue.waiting.put(LocalDateTime.now().minusSeconds(1), other);
        assertThat(queue.pool()).isSameAs(other);
        other.getStatus().setSuccess();
        queue.release();
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).hasSize(1);
        assertThat(queue.peek().getFirst()).isInstanceOf(UpdateAnomalyStatusCommand.class);
        assertThat(container.peek()).containsExactly(queue.peek().getFirst());
        ThreadIterationDriver.execute(thread);
        assertThat(queue.peek()).hasSize(1);
        verify(core, times(4)).pushIfIdle(any());
        verify(core, never()).push(any());
    }

    @Test
    void productionLoopRespectsConfiguredPauseBetweenIterations() throws Exception {
        assertProductionLoopPause(false);
    }

    @Test
    void productionLoopRespectsConfiguredPauseAfterAnIterationFails() throws Exception {
        assertProductionLoopPause(true);
    }

    private static void assertProductionLoopPause(boolean failFirst) throws Exception {
        Core core = mock(Core.class);
        AnomalyCoordinator coordinator = mock(AnomalyCoordinator.class);
        ExpressionService expressions = mock(ExpressionService.class);
        AnomalyThread thread = thread(core, expressions, coordinator);
        thread.getThreadEntity().commandLimit = "-1";
        thread.getThreadEntity().pause = "1S";
        when(core.isDequeReady()).thenReturn(true);
        when(expressions.evaluateCoordinates("p[1:2:3]")).thenReturn(List.of(new PlanetData(colony())));
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch second = new CountDownLatch(1);
        AtomicInteger steps = new AtomicInteger();
        when(coordinator.step(any(), any(), any(), any(), anyLong())).thenAnswer(invocation -> {
            if (steps.incrementAndGet() == 1) {
                first.countDown();
                if (failFirst) throw new IllegalStateException("simulated anomaly failure");
            } else {
                thread.destroy();
                second.countDown();
            }
            return "Waiting";
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            var running = executor.submit(thread);
            try {
                assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(second.await(300, TimeUnit.MILLISECONDS)).isFalse();
                assertThat(second.await(5, TimeUnit.SECONDS)).isTrue();
                running.get(5, TimeUnit.SECONDS);
            } finally {
                thread.destroy();
            }
        }
        assertThat(steps).hasValue(2);
        if (failFirst) {
            assertThat(thread.getNotifications()).containsKey("simulated anomaly failure");
        }
    }

    private static AnomalyThread thread(Core core, ExpressionService expressions, AnomalyCoordinator coordinator) {
        ConfigRepository configs = mock(ConfigRepository.class);
        when(configs.findByThread_Module_NameAndThread_Name("test", "main")).thenReturn(List.of());
        AnomalyThread thread = new AnomalyThread(configs, coordinator);
        ThreadEntity entity = new ThreadEntity("anomaly", new ModuleEntity("test"), "anomaly");
        entity.id = 1L;
        new ConfigEntity(entity, "source", "p[1:2:3]");
        new ConfigEntity(entity, "ships", "explorer:1");
        thread.setThreadEntity(entity);
        ReflectionTestUtils.setField(thread, "core", core);
        ReflectionTestUtils.setField(thread, "expressionService", expressions);
        return thread;
    }

    private static ColonyEntity colony() {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 12;
        colony.galaxy = 1;
        colony.system = 2;
        colony.position = 3;
        return colony;
    }
}
