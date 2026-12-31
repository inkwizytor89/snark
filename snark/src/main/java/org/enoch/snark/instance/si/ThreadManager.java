package org.enoch.snark.instance.si;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.enoch.common.config.ConfigDefinition;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.common.config.ManagedThread;
import org.enoch.common.time.Duration;
import org.enoch.common.time.Schedule;
import org.enoch.common.time.TimeScheduler;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.ThreadRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.ThreadBeanFactory;
import org.enoch.snark.instance.si.module.DatabaseThreadTypeRegistry;
import org.enoch.snark.instance.si.module.consumer.ConsumerThread;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static java.util.Collections.emptyList;

@Service
@RequiredArgsConstructor
@Slf4j
@Order(2)
public class ThreadManager implements ApplicationRunner {

    private static final LocalDateTime EARLIEST_UPDATE = LocalDateTime.MIN;
    private static final long STOP_TIMEOUT_SECONDS = 5;

    private final ThreadRepository threadRepository;
    private final ThreadBeanFactory threadBeanFactory;
    private final DatabaseThreadTypeRegistry typeRegistry;
    private final ExpressionService expressionService;
    private final Map<String, ManagedThreadRuntime> managedThreads = new ConcurrentHashMap<>();
    private volatile boolean startupPropertiesLoadedComplete;
    private boolean shuttingDown;

    @Override
    public void run(ApplicationArguments args) {
        startupPropertiesLoadedComplete = true;
        synchronizeThreads();
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 30_000)
    @Transactional(readOnly = true)
    public synchronized void synchronizeThreads() {
        if (!startupPropertiesLoadedComplete || shuttingDown) {
            return;
        }

        Map<String, List<ThreadEntity>> threadsMap = fetchThreadsByModule();
        List<ThreadEntity> activeThreads = new ArrayList<>();
        for (Map.Entry<String, List<ThreadEntity>> entry : threadsMap.entrySet()) {
            activeThreads.addAll(extractActiveThreads(entry.getValue()));
        }
        stopInactiveThreads(activeThreads);
        startNewActiveThreads(activeThreads);
        resetChangedThreads(activeThreads);
    }

    private Map<String, List<ThreadEntity>> fetchThreadsByModule() {
        Map<String, List<ThreadEntity>> grouped = new HashMap<>();
        for (ThreadEntity thread : threadRepository.findAllWithModule()) {
            grouped.computeIfAbsent(thread.module.name, ignored -> new ArrayList<>()).add(thread);
        }
        return grouped;
    }

    private List<ThreadEntity> extractActiveThreads(List<ThreadEntity> moduleThreads) {
        ModuleEntity module = moduleThreads.get(0).module;
        boolean shouldBeActive = shouldBeActive(module.time, module.conditions);
        if (!shouldBeActive) return emptyList();

        return moduleThreads.stream()
                .filter(thread -> !isMainThread(thread))
                .filter(thread -> shouldBeActive(thread.time, thread.conditions))
                .toList();
    }

    private boolean shouldBeActive(String time, String conditions) {
        return isTimeOn(time) && expressionService.evaluateCondition(conditions, Map.of());
    }

    private boolean isMainThread(ThreadEntity thread) {
        return "main".equals(thread.name);
    }

    private void stopInactiveThreads(List<ThreadEntity> activeThreads) {
        Set<String> activeThreadIdentities = activeThreads.stream()
                .map(ThreadEntity::getThreadIdentity)
                .collect(java.util.stream.Collectors.toSet());

        managedThreads.keySet().stream()
                .filter(identity -> !activeThreadIdentities.contains(identity))
                .toList()
                .forEach(this::stopThread);
    }

    private void startNewActiveThreads(List<ThreadEntity> activeThreads) {
        for (ThreadEntity thread : activeThreads) {
            String identity = thread.getThreadIdentity();
            if (managedThreads.containsKey(identity)) {
                continue;
            }

            Class<? extends AbstractThread> threadClass = resolveThreadClass(thread);
            if (threadClass == null) {
                continue;
            }

            startThread(thread.getThreadIdentity(), threadClass, thread,
                    normalizeUpdate(thread.module.updated), normalizeUpdate(thread.updated));
        }
    }

    private void resetChangedThreads(List<ThreadEntity> activeThreads) {
        for (ThreadEntity thread : activeThreads) {
            String identity = thread.getThreadIdentity();
            ManagedThreadRuntime current = managedThreads.get(identity);
            if (current == null) {
                continue;
            }

            LocalDateTime moduleUpdated = normalizeUpdate(thread.module.updated);
            LocalDateTime threadUpdated = normalizeUpdate(thread.updated);
            if (!hasChanged(current, moduleUpdated, threadUpdated)) {
                continue;
            }

            Class<? extends AbstractThread> threadClass = resolveThreadClass(thread);
            if (threadClass == null) {
                stopThread(identity);
                continue;
            }

            if (stopThread(identity)) {
                startThread(identity, threadClass, thread, moduleUpdated, threadUpdated);
            }
        }
    }

    private boolean hasChanged(
            ManagedThreadRuntime current,
            LocalDateTime moduleUpdated,
            LocalDateTime threadUpdated
    ) {
        return moduleUpdated.isAfter(current.moduleUpdated)
                || threadUpdated.isAfter(current.threadUpdated);
    }

    private Class<? extends AbstractThread> resolveThreadClass(ThreadEntity thread) {
        return typeRegistry.resolve(thread.type).orElseGet(() -> {
            log.error("Unsupported database thread type '{}' for {}",
                    thread.type, thread.getThreadIdentity());
            return null;
        });
    }

    private boolean isTimeOn(String time) {
        return TimeScheduler.parse(time).isOn();
    }

    private LocalDateTime normalizeUpdate(LocalDateTime updated) {
        return updated == null ? EARLIEST_UPDATE : updated;
    }

    private void startThread(
            String identity,
            Class<? extends AbstractThread> threadClass,
            ThreadEntity entity,
            LocalDateTime moduleUpdated,
            LocalDateTime threadUpdated
    ) {
        AbstractThread thread = threadBeanFactory.create(threadClass, entity);
        ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
            Thread worker = new Thread(task, "snark-db-" + identity);
            worker.setDaemon(true);
            return worker;
        });
        executor.submit(() -> {
            try {
                thread.run();
            } catch (RuntimeException | Error failure) {
                log.error("Database thread {} terminated with an error", identity, failure);
                throw failure;
            }
        });
        managedThreads.put(identity, new ManagedThreadRuntime(thread, executor, moduleUpdated, threadUpdated));
        log.info("Started database thread {}", identity);
    }

    private boolean stopThread(String identity) {
        ManagedThreadRuntime managed = managedThreads.get(identity);
        if (managed == null) {
            return true;
        }
        managed.thread.destroy();
        if (managed.thread instanceof ConsumerThread consumer) {
            consumer.interruptUnlessClosing(managed.executor::shutdownNow);
            managed.executor.shutdown();
        } else {
            managed.executor.shutdownNow();
        }
        try {
            if (!managed.executor.awaitTermination(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.error("Timed out stopping database thread {}; replacement will not start", identity);
                return false;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log.error("Interrupted while stopping database thread {}; replacement will not start", identity, exception);
            return false;
        }
        threadBeanFactory.destroy(managed.thread);
        managedThreads.remove(identity, managed);
        log.info("Stopped database thread {}", identity);
        return true;
    }

    public synchronized void closeBrowserSessions() {
        shuttingDown = true;
        List<String> consumers = managedThreads.entrySet().stream()
                .filter(entry -> entry.getValue().thread() instanceof ConsumerThread)
                .map(Map.Entry::getKey)
                .toList();
        System.out.println("[SHUTDOWN][THREAD_MANAGER] Closing browser sessions for "
                + consumers.size() + " consumer thread(s)");
        boolean allStopped = true;
        for (String consumer : consumers) {
            if (!stopThread(consumer)) {
                allStopped = false;
            }
        }
        if (!allStopped) {
            throw new IllegalStateException("Some consumer browser sessions did not stop");
        }
        System.out.println("[SHUTDOWN][THREAD_MANAGER] Browser session shutdown requests completed");
    }

    @jakarta.annotation.PreDestroy
    public synchronized void shutdown() {
        shuttingDown = true;
        for (String identity : new HashSet<>(managedThreads.keySet())) {
            stopThread(identity);
        }
    }

    private record ManagedThreadRuntime(
            AbstractThread thread,
            ExecutorService executor,
            LocalDateTime moduleUpdated,
            LocalDateTime threadUpdated
    ) {
    }

    public List<ThreadDefinition> managedDefinitions() {
        return managedThreads.values().stream()
                .map(ManagedThreadRuntime::thread)
                .map(this::managedDefinition)
                .toList();
    }

    public List<ManagedThread> managedThreadStatuses() {
        return managedThreads.entrySet().stream()
                .map(entry -> {
                    AbstractThread thread = entry.getValue().thread();
                    return new ManagedThread(
                            entry.getKey(),
                            thread.getCurrentStateDescription(),
                            thread.getManagedParameters());
                })
                .toList();
    }

    private ThreadDefinition managedDefinition(AbstractThread thread) {
        ThreadEntity entity = thread.getThreadEntity();
        ThreadDefinition definition = entity == null
                ? thread.threadConfiguration(null, null)
                : thread.threadConfiguration(entity.name,
                        entity.module == null ? null : entity.module.name);
        if (definition == null || entity == null) {
            return definition;
        }

        definition.setUpdated(entity.updated);
        definition.setName(entity.name);
        definition.setModule(entity.module == null ? null : entity.module.name);
        definition.setType(entity.type);
        definition.setCreatedOn(entity.createdOn);

        String moduleName = entity.module == null ? null : entity.module.name;
        List<ConfigDefinition> controlConfigs = List.of(
                new ConfigDefinition("time", entity.time, Schedule.class, false,
                        "Schedule controlling when the thread can run."),
                new ConfigDefinition("pause", entity.pause, Duration.class, false,
                        "Pause duration between thread processing cycles."),
                new ConfigDefinition("command_limit", entity.commandLimit, false,
                        "Maximum number of commands processed concurrently; -1 means unlimited."),
                new ConfigDefinition("conditions", entity.conditions, false,
                        "Conditions that must be satisfied before the thread can run.")
        );

        List<ConfigDefinition> configs = new ArrayList<>(controlConfigs);
        if (definition.getConfigs() != null) {
            configs.addAll(definition.getConfigs());
        }
        definition.setConfigs(configs);
        return definition;
    }

}
