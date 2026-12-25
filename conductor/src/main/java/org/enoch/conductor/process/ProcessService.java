package org.enoch.conductor.process;

import org.enoch.conductor.discord.DiscordStatusNotifier;
import org.enoch.conductor.instance.InstanceProfile;
import org.enoch.conductor.instance.InstanceRuntime;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.ws.WorkerSocketHandler;
import org.enoch.common.status.ServerStatus;
import org.enoch.common.status.StatusDetails;
import org.enoch.common.time.TimeScheduler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
public class ProcessService {

    private static final long GRACEFUL_STOP_TIMEOUT_SECONDS = 5;

    private final Map<String, InstanceRuntime> runtimes = new ConcurrentHashMap<>();
    private final Map<String, InstanceProfile> managedProfiles = new ConcurrentHashMap<>();
    private final Set<String> stoppingInstances = ConcurrentHashMap.newKeySet();
    private final Set<String> startingInstances = ConcurrentHashMap.newKeySet();
    private final Set<String> automaticInstances = ConcurrentHashMap.newKeySet();
    private volatile boolean shuttingDown;
    private final String instancesDirPath;
    private final long workerDisconnectTimeoutMillis;
    private final ProfileRepository profileRepository;
    private final WorkerSocketHandler workerSocketHandler;
    private final WorkerProcessLauncher workerProcessLauncher;
    private final InstanceLogService instanceLogService;
    private final ObjectProvider<DiscordStatusNotifier> discordStatusNotifierProvider;

    public ProcessService(@Value("${conductor.instances-dir:instances}") String instancesDirPath,
                          @Value("${conductor.worker-disconnect-timeout:30000}") long workerDisconnectTimeoutMillis,
                          ProfileRepository profileRepository,
                          WorkerSocketHandler workerSocketHandler,
                          WorkerProcessLauncher workerProcessLauncher,
                          InstanceLogService instanceLogService,
                          ObjectProvider<DiscordStatusNotifier> discordStatusNotifierProvider) {
        this.instancesDirPath = instancesDirPath;
        this.workerDisconnectTimeoutMillis = workerDisconnectTimeoutMillis;
        this.profileRepository = profileRepository;
        this.workerSocketHandler = workerSocketHandler;
        this.workerProcessLauncher = workerProcessLauncher;
        this.instanceLogService = instanceLogService;
        this.discordStatusNotifierProvider = discordStatusNotifierProvider;
        this.workerSocketHandler.setRestartRequestHandler(this::requestRestart);
    }

    @PostConstruct
    public void autoStartInstances() {
        applyAutomaticSchedules();
    }

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed(ContextClosedEvent event) {
        shutdown();
    }

    @PreDestroy
    public synchronized void shutdown() {
        shuttingDown = true;
        List<Map.Entry<String, InstanceRuntime>> activeRuntimes = new ArrayList<>(runtimes.entrySet());
        Map<String, Boolean> stopRequests = new HashMap<>();

        for (Map.Entry<String, InstanceRuntime> entry : activeRuntimes) {
            String id = entry.getKey();
            stoppingInstances.add(id);
            stopRequests.put(id, requestGracefulStop(id));
        }

        boolean interrupted = false;
        for (Map.Entry<String, InstanceRuntime> entry : activeRuntimes) {
            String id = entry.getKey();
            InstanceRuntime runtime = entry.getValue();
            try {
                stopRuntimeAfterRequest(id, runtime, stopRequests.get(id), false);
            } catch (InterruptedException e) {
                interrupted = true;
                Thread.interrupted();
                Process process = runtime.getProcess();
                process.destroyForcibly();
                try {
                    if (process.waitFor(5, TimeUnit.SECONDS)) {
                        runtime.setOnline(false);
                        runtimes.remove(id, runtime);
                    } else {
                        System.err.println("Instance did not terminate after interruption during conductor shutdown: " + id);
                    }
                } catch (InterruptedException interruptedException) {
                    interrupted = true;
                    Thread.interrupted();
                    System.err.println("Interrupted again while forcing instance to stop: " + id);
                }
            } catch (RuntimeException e) {
                System.err.println("Failed to stop instance " + id + " during conductor shutdown: " + e.getMessage());
                e.printStackTrace();
            } finally {
                stoppingInstances.remove(id);
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Starts an instance based on its profile.
     */
    public synchronized void start(InstanceProfile profile) throws Exception {
        automaticInstances.remove(profile.getId());
        start(profile, true);
    }

    public synchronized void startWithoutProperties(InstanceProfile profile) throws Exception {
        automaticInstances.remove(profile.getId());
        start(profile, false);
    }

    private synchronized void start(InstanceProfile profile, boolean withProperties) throws Exception {
        if (shuttingDown) {
            throw new IllegalStateException("Cannot start an instance while the conductor is shutting down");
        }
        managedProfiles.put(profile.getId(), profile);
        InstanceRuntime currentRuntime = runtimes.get(profile.getId());
        if (currentRuntime != null && currentRuntime.getProcess().isAlive()) {
            System.out.println("Instance with id " + profile.getId() + " is already running");
            return;
        }
        if (currentRuntime != null) {
            runtimes.remove(profile.getId(), currentRuntime);
        }

        Path instanceDir = Path.of(instancesDirPath, profile.getId());
        Files.createDirectories(instanceDir);
        instanceLogService.prepareLogs(instanceDir);
        long startedAt = System.currentTimeMillis();
        Process process = withProperties
                ? workerProcessLauncher.launch(profile, instanceDir,
                        profileRepository.resolvePropertiesPath(profile))
                : workerProcessLauncher.launch(profile, instanceDir);
        try {
            instanceLogService.capture(profile.getId(), process, instanceDir);
        } catch (IOException e) {
            process.destroyForcibly();
            try {
                process.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                e.addSuppressed(interruptedException);
            }
            throw e;
        }

        InstanceRuntime runtime = new InstanceRuntime();
        runtime.setProcess(process);
        runtime.setPid(process.pid());
        runtime.setOnline(true);
        runtime.setStartedAt(startedAt);
        runtimes.put(profile.getId(), runtime);
        System.out.println("Started instance with id " + profile.getId() + " and pid " + process.pid());
        publishState(profile.getId(), "starting");
    }

    /**
     * Stops a running instance.
     */
    public synchronized void stop(String id) {
        managedProfiles.remove(id);
        startingInstances.remove(id);
        automaticInstances.remove(id);
        stopRuntime(id, runtimes.get(id));
    }

    private void stopRuntime(String id, InstanceRuntime runtime) {
        stopRuntime(id, runtime, true);
    }

    private void stopRuntime(String id, InstanceRuntime runtime, boolean notifyStopped) {

        if (runtime == null) {
            System.err.println("Instance with id " + id + " is not running");
            return;
        }

        System.err.println("Stopping instance with id " + id + " and pid " + runtime.getPid());
        stoppingInstances.add(id);
        try {
            stopRuntimeAfterRequest(id, runtime, requestGracefulStop(id), notifyStopped);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while stopping instance " + id, e);
        } finally {
            if (notifyStopped) {
                stoppingInstances.remove(id);
            }
        }
    }

    private boolean requestGracefulStop(String id) {
        try {
            return workerSocketHandler.requestStop(id);
        } catch (Exception e) {
            System.err.println("Failed to request graceful shutdown for instance " + id + ": " + e.getMessage());
            return false;
        }
    }

    private void stopRuntimeAfterRequest(String id, InstanceRuntime runtime, boolean stopRequested,
                                         boolean notifyStopped) throws InterruptedException {
        Process process = runtime.getProcess();
        if (!stopRequested || !process.waitFor(GRACEFUL_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Process did not terminate after forced shutdown: " + id);
                }
            }
        }
        runtime.setOnline(false);
        runtimes.remove(id, runtime);
        if (notifyStopped) {
            publishState(id, "stopped");
        }
    }

    /**
     * Restarts an instance.
     */
    public synchronized void restart(InstanceProfile profile) throws Exception {
        managedProfiles.put(profile.getId(), profile);
        String id = profile.getId();
        InstanceRuntime runtime = runtimes.get(id);
        if (runtime != null && runtime.getProcess().isAlive()) {
            stoppingInstances.add(id);
        } else {
            startingInstances.add(id);
        }
        try {
            if (runtime != null && runtime.getProcess().isAlive()) {
                publishState(id, "stopping");
                stopRuntime(id, runtime, false);
            }
            startingInstances.add(id);
            stoppingInstances.remove(id);
            Thread.sleep(1000);
            start(profile, true);
        } finally {
            stoppingInstances.remove(id);
            startingInstances.remove(id);
            if (runtime != null) {
                runtime.setRestartRequested(false);
            }
        }
    }

    @Scheduled(fixedRate = 60000)
    public synchronized void applyAutomaticSchedules() {
        if (shuttingDown) {
            return;
        }
        List<InstanceProfile> profiles;
        try {
            profiles = profileRepository.loadAll();
        } catch (Exception e) {
            System.err.println("Failed to load automatic instance schedules: " + e.getMessage());
            e.printStackTrace();
            return;
        }
        for (InstanceProfile profile : profiles) {
            try {
                String id = profile.getId();
                if (profile.getAutoStart().startsWith("off")) {
                    automaticInstances.remove(id);
                    if (managedProfiles.containsKey(id)) {
                        managedProfiles.put(id, profile);
                    }
                    continue;
                }
                automaticInstances.add(id);
                managedProfiles.put(id, profile);
                boolean shouldRun = TimeScheduler.parse(profile.getAutoStart()).isOn();
                boolean running = isRunning(id);
                if (shouldRun && !running) {
                    start(profile, true);
                } else if (!shouldRun && running) {
                    stopRuntime(id, runtimes.get(id));
                }
            } catch (Exception e) {
                System.err.println("Failed to apply automatic schedule for instance " + profile.getId() + ": " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    @Scheduled(fixedDelayString = "${conductor.instances-monitor-interval:5000}")
    public synchronized void recoverUnexpectedlyStoppedInstances() {
        if (shuttingDown) {
            return;
        }
        for (Map.Entry<String, InstanceProfile> entry : managedProfiles.entrySet()) {
            String id = entry.getKey();
            InstanceProfile profile = entry.getValue();
            InstanceRuntime runtime = runtimes.get(id);
            try {
                boolean automaticOff = automaticInstances.contains(id)
                        && !TimeScheduler.parse(profile.getAutoStart()).isOn();
                if (runtime != null && runtime.isRestartRequested()) {
                    if (automaticOff) {
                        runtime.setRestartRequested(false);
                        stoppingInstances.remove(id);
                        continue;
                    }
                    System.err.println("Worker requested restart; restarting instance " + id);
                    restart(profile);
                    continue;
                }
                if (runtime == null || !runtime.getProcess().isAlive()) {
                    if (automaticOff) {
                        if (runtime != null) {
                            runtimes.remove(id, runtime);
                        }
                        continue;
                    }
                    if (runtime != null) {
                        runtime.setOnline(false);
                        runtimes.remove(id, runtime);
                        System.err.println("Worker process exited unexpectedly; restarting instance " + id);
                    }
                    startingInstances.add(id);
                    try {
                        start(profile, true);
                    } finally {
                        startingInstances.remove(id);
                    }
                    continue;
                }

                if (workerSocketHandler.isRegistered(id)) {
                    runtime.setWorkerRegistered(true);
                    runtime.setDisconnectedSince(0);
                } else if (hasRegisteredCurrentProcess(runtime, id)) {
                    runtime.setWorkerRegistered(true);
                    long now = System.currentTimeMillis();
                    if (runtime.getDisconnectedSince() == 0) {
                        runtime.setDisconnectedSince(now);
                        publishState(id, "disconnected");
                    } else if (now - runtime.getDisconnectedSince() >= workerDisconnectTimeoutMillis) {
                        System.err.println("Worker remained disconnected; restarting instance " + id);
                        restart(profile);
                    }
                }

            } catch (Exception e) {
                System.err.println("Failed to recover instance " + id + ": " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    private void publishState(String id, String state) {
        if (discordStatusNotifierProvider == null) {
            return;
        }
        DiscordStatusNotifier discordStatusNotifier = discordStatusNotifierProvider.getIfAvailable();
        if (discordStatusNotifier != null) {
            discordStatusNotifier.publishState(id, state);
        }
    }

    private void requestRestart(String id, String reason) {
        if (shuttingDown || stoppingInstances.contains(id)) {
            System.err.println("Ignoring restart request while instance is stopping: " + id);
            return;
        }
        InstanceRuntime runtime = runtimes.get(id);
        if (runtime == null || !runtime.getProcess().isAlive()) {
            System.err.println("Ignoring restart request from an unmanaged or stopped worker " + id);
            return;
        }
        runtime.setRestartRequested(true);
        stoppingInstances.add(id);
        System.err.println("Worker restart requested for " + id + ": " + reason);
    }

    /**
     * Checks if an instance is running.
     */
    public boolean isRunning(String id) {
        InstanceRuntime runtime = runtimes.get(id);
        return runtime != null && runtime.getProcess().isAlive();
    }

    public String getState(String id) {
        if (stoppingInstances.contains(id)) {
            return "stopping";
        }
        if (startingInstances.contains(id)) {
            return "starting";
        }
        InstanceRuntime runtime = runtimes.get(id);
        if (runtime == null || !runtime.getProcess().isAlive()) {
            return "stopped";
        }

        String lastStatusMessage = getLastStatusMessage(id);
        long lastStatusUpdatedAt = getLastStatusUpdatedAt(id);
        if (lastStatusUpdatedAt >= runtime.getStartedAt()
                && lastStatusMessage != null && lastStatusMessage.startsWith("Waiting for next attempt at ")) {
            return "logged_out";
        }

        if (workerSocketHandler.isRegistered(id)) {
            runtime.setWorkerRegistered(true);
            runtime.setDisconnectedSince(0);
            return lastStatusUpdatedAt >= runtime.getStartedAt()
                    && !"starting".equals(workerSocketHandler.getLastWorkerState(id))
                    ? "running" : "starting";
        }

        return hasRegisteredCurrentProcess(runtime, id) ? "disconnected" : "starting";
    }

    private boolean hasRegisteredCurrentProcess(InstanceRuntime runtime, String id) {
        return runtime.hasWorkerRegistered()
                || workerSocketHandler.getLastRegisteredAt(id) >= runtime.getStartedAt();
    }

    /**
     * Gets the runtime information for an instance.
     */
    public InstanceRuntime getRuntime(String id) {
        return runtimes.get(id);
    }

    public boolean requestStatus(String id) throws Exception {
        return workerSocketHandler.requestStatus(id);
    }

    public StatusDetails requestStatusDetails(String id, int offset, int limit) throws Exception {
        return workerSocketHandler.requestStatusDetails(id, offset, limit);
    }

    public String getLastStatusMessage(String id) {
        return workerSocketHandler.getLastStatusMessage(id);
    }

    public ServerStatus getLastServerStatus(String id) {
        return workerSocketHandler.getLastServerStatus(id);
    }

    public long getLastStatusUpdatedAt(String id) {
        return workerSocketHandler.getLastStatusUpdatedAt(id);
    }

    public boolean isWorkerConnected(String id) {
        return workerSocketHandler.isRegistered(id);
    }

    /**
     * Gets all running runtimes.
     */
    public Map<String, InstanceRuntime> getAllRuntimes() {
        return new ConcurrentHashMap<>(runtimes);
    }
}