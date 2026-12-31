package org.enoch.snark.instance.si;

import org.enoch.common.config.ConfigDefinition;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.common.config.ManagedThread;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.ThreadRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.ThreadBeanFactory;
import org.enoch.snark.instance.si.module.DatabaseThreadTypeRegistry;
import org.enoch.snark.instance.si.module.anomaly.AnomalyThread;
import org.enoch.snark.instance.si.module.update.UpdateThread;
import org.enoch.snark.instance.si.module.consumer.ConsumerThread;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class ThreadManagerTest {

    private final ThreadRepository threadRepository = mock(ThreadRepository.class);
    private final ThreadBeanFactory threadBeanFactory = mock(ThreadBeanFactory.class);
    private final ExpressionService expressionService = mock(ExpressionService.class);

    private ThreadManager manager;
    private ThreadEntity databaseThread;

    @BeforeEach
    void setUp() {
        manager = new ThreadManager(
                threadRepository,
                threadBeanFactory,
                new DatabaseThreadTypeRegistry(),
                expressionService
        );
        ModuleEntity module = new ModuleEntity("database-module");
        module.id = 1L;
        module.time = "on";
        module.conditions = "[]";
        databaseThread = new ThreadEntity("worker", module, "update");
        databaseThread.id = 2L;
        databaseThread.time = "on";
        databaseThread.conditions = "[]";
        databaseThread.updated = LocalDateTime.parse("2026-01-01T10:00:00");

        when(threadRepository.findAllWithModule()).thenAnswer(invocation -> List.of(databaseThread));
        when(expressionService.evaluateCondition(anyString(), anyMap())).thenReturn(true);

        try {
            java.lang.reflect.Field startupLoaded = ThreadManager.class
                    .getDeclaredField("startupPropertiesLoadedComplete");
            startupLoaded.setAccessible(true);
            startupLoaded.setBoolean(manager, true);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    void keepsUnchangedThreadAndRestartsWhenDatabaseUpdateAdvances() {
        AbstractThread firstInstance = mock(AbstractThread.class);
        AbstractThread secondInstance = mock(AbstractThread.class);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread))
                .thenReturn(firstInstance, secondInstance);

        manager.synchronizeThreads();
        manager.synchronizeThreads();

        verify(threadBeanFactory, times(1)).create(UpdateThread.class, databaseThread);

        databaseThread.updated = databaseThread.updated.plusSeconds(1);
        manager.synchronizeThreads();

        verify(threadBeanFactory, times(2)).create(UpdateThread.class, databaseThread);
        verify(threadBeanFactory).destroy(firstInstance);

        when(threadRepository.findAllWithModule()).thenReturn(List.of());
        manager.synchronizeThreads();
        verify(threadBeanFactory).destroy(secondInstance);
    }

    @Test
    void registersAnomalyThreadType() {
        assertEquals(AnomalyThread.class,
                new DatabaseThreadTypeRegistry().resolve("anomaly").orElseThrow());
    }

    @Test
    void managedDefinitionsPutThreadControlConfigsAtTheBeginning() {
        AbstractThread runningInstance = mock(AbstractThread.class);
        databaseThread.pause = "30S";
        databaseThread.commandLimit = "25";
        databaseThread.conditions = "thread-condition";

        ThreadDefinition threadDefinition = new ThreadDefinition("update", "update", "Update description", List.of(
                new ConfigDefinition("refresh", "12M", false, "Refresh interval")));
        when(runningInstance.threadConfiguration("worker", "database-module")).thenReturn(threadDefinition);
        when(runningInstance.getThreadEntity()).thenReturn(databaseThread);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(runningInstance);

        manager.synchronizeThreads();

        List<ThreadDefinition> definitions = manager.managedDefinitions();
        assertEquals(1, definitions.size());
        List<ConfigDefinition> configs = definitions.getFirst().getConfigs();
        assertEquals(List.of("time", "pause", "command_limit", "conditions"),
                configs.subList(0, 4).stream().map(ConfigDefinition::getKey).toList());
        assertEquals("30S", configs.get(1).getValue());
        assertEquals("25", configs.get(2).getValue());
        assertEquals("thread-condition", configs.get(3).getValue());
        assertEquals("database-module", definitions.getFirst().getModule());
        assertEquals("worker", definitions.getFirst().getName());
        assertEquals("refresh", configs.get(4).getKey());
    }

    @Test
    void reportsRunningThreadNamesDescriptionsAndParameters() {
        AbstractThread runningInstance = mock(AbstractThread.class);
        when(runningInstance.getThreadEntity()).thenReturn(databaseThread);
        when(runningInstance.getCurrentStateDescription()).thenReturn("Refreshing status");
        when(runningInstance.getManagedParameters()).thenReturn(java.util.Map.of("interval", "5m"));
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(runningInstance);

        manager.synchronizeThreads();

        assertEquals(List.of(new ManagedThread(
                "database-module.worker", "Refreshing status", java.util.Map.of("interval", "5m"))),
                manager.managedThreadStatuses());
    }

    @Test
    void stopsAnExistingThreadWhenItNoLongerQualifiesToRun() {
        AbstractThread runningInstance = mock(AbstractThread.class);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(runningInstance);

        manager.synchronizeThreads();
        when(expressionService.evaluateCondition(eq("[]"), anyMap())).thenReturn(false);
        manager.synchronizeThreads();

        verify(threadBeanFactory).destroy(runningInstance);
    }

    @Test
    void initializesThreadIdentityWithoutReadingThreadOrModuleConfigs() {
        AbstractThread runningInstance = mock(AbstractThread.class);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(runningInstance);

        new ConfigEntity(databaseThread, "source", "#all_moons()");
        when(threadRepository.findAllWithModule()).thenReturn(List.of(databaseThread));

        manager.synchronizeThreads();

        verify(threadBeanFactory).create(UpdateThread.class, databaseThread);
    }

    @Test
    void doesNotStartThreadWhenModuleScheduleIsOff() {
        databaseThread.module.time = "off";
        when(threadRepository.findAllWithModule()).thenReturn(List.of(databaseThread));

        manager.synchronizeThreads();

        verifyNoInteractions(threadBeanFactory);
    }

    @Test
    void doesNotStartThreadWhenItsScheduleIsOff() {
        databaseThread.time = "off";

        manager.synchronizeThreads();

        verifyNoInteractions(threadBeanFactory);
    }

    @Test
    void moduleConditionStopsAllThreadsInThatModule() {
        AbstractThread runningInstance = mock(AbstractThread.class);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(runningInstance);
        manager.synchronizeThreads();

        databaseThread.module.conditions = "module-condition";
        when(expressionService.evaluateCondition(eq("module-condition"), anyMap())).thenReturn(false);
        manager.synchronizeThreads();

        verify(threadBeanFactory).destroy(runningInstance);
    }

    @Test
    void threadConditionPreventsStartingThatThread() {
        databaseThread.conditions = "thread-condition";
        when(expressionService.evaluateCondition(eq("thread-condition"), anyMap())).thenReturn(false);

        manager.synchronizeThreads();

        verifyNoInteractions(threadBeanFactory);
    }

    @Test
    void threadConditionStopsAnExistingThread() {
        AbstractThread runningInstance = mock(AbstractThread.class);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(runningInstance);
        manager.synchronizeThreads();

        databaseThread.conditions = "thread-condition";
        when(expressionService.evaluateCondition(eq("thread-condition"), anyMap())).thenReturn(false);
        manager.synchronizeThreads();

        verify(threadBeanFactory).destroy(runningInstance);
    }

    @Test
    void waitsForWorkerExitBeforeDestroyingBeanAndStartingReplacement() throws Exception {
        AbstractThread first = mock(AbstractThread.class);
        AbstractThread second = mock(AbstractThread.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(first, second);
        doAnswer(invocation -> {
            started.countDown();
            try {
                release.await();
            } catch (InterruptedException exception) {
                interrupted.countDown();
                while (release.getCount() != 0) {
                    try {
                        release.await();
                    } catch (InterruptedException ignored) {
                    }
                }
            }
            return null;
        }).when(first).run();

        var executor = Executors.newSingleThreadExecutor();
        try {
            manager.synchronizeThreads();
            assertTrue(started.await(5, TimeUnit.SECONDS));
            databaseThread.updated = databaseThread.updated.plusSeconds(1);
            var restart = executor.submit(manager::synchronizeThreads);
            assertTrue(interrupted.await(5, TimeUnit.SECONDS));

            verify(threadBeanFactory, never()).destroy(first);
            verify(threadBeanFactory, times(1)).create(UpdateThread.class, databaseThread);
            assertFalse(restart.isDone());

            release.countDown();
            restart.get(5, TimeUnit.SECONDS);
            verify(threadBeanFactory).destroy(first);
            verify(threadBeanFactory, times(2)).create(UpdateThread.class, databaseThread);
        } finally {
            release.countDown();
            executor.shutdownNow();
            manager.shutdown();
        }
    }

    @Test
    void interruptionDoesNotDestroyRunningBeanOrStartReplacement() throws Exception {
        AbstractThread first = mock(AbstractThread.class);
        AbstractThread second = mock(AbstractThread.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch exited = new CountDownLatch(1);
        when(threadBeanFactory.create(UpdateThread.class, databaseThread)).thenReturn(first, second);
        doAnswer(invocation -> {
            started.countDown();
            try {
                while (release.getCount() != 0) {
                    try {
                        release.await();
                    } catch (InterruptedException ignored) {
                    }
                }
            } finally {
                exited.countDown();
            }
            return null;
        }).when(first).run();

        var executor = Executors.newSingleThreadExecutor();
        try {
            manager.synchronizeThreads();
            assertTrue(started.await(5, TimeUnit.SECONDS));
            databaseThread.updated = databaseThread.updated.plusSeconds(1);
            var restart = executor.submit(() -> {
                Thread.currentThread().interrupt();
                manager.synchronizeThreads();
                return Thread.currentThread().isInterrupted();
            });
            assertTrue(restart.get(5, TimeUnit.SECONDS));
            verify(threadBeanFactory, never()).destroy(first);
            verify(threadBeanFactory, times(1)).create(UpdateThread.class, databaseThread);

            release.countDown();
            assertTrue(exited.await(5, TimeUnit.SECONDS));
            manager.synchronizeThreads();
            verify(threadBeanFactory).destroy(first);
            verify(threadBeanFactory, times(2)).create(UpdateThread.class, databaseThread);
        } finally {
            release.countDown();
            executor.shutdownNow();
            manager.shutdown();
        }
    }

    @Test
    void browserShutdownPreventsScheduledConsumerRestart() {
        ConsumerThread consumer = mock(ConsumerThread.class);
        databaseThread.type = "consumer";
        when(threadBeanFactory.create(ConsumerThread.class, databaseThread)).thenReturn(consumer);

        manager.synchronizeThreads();
        manager.closeBrowserSessions();
        manager.synchronizeThreads();

        verify(threadBeanFactory).destroy(consumer);
        verify(threadBeanFactory, times(1)).create(ConsumerThread.class, databaseThread);
    }

}
