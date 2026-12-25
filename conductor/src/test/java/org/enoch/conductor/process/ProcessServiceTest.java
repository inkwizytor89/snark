package org.enoch.conductor.process;

import org.enoch.conductor.instance.InstanceProfile;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.ws.WorkerSocketHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

class ProcessServiceTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldNotRestartConnectedWorkerWhileItIsWaitingInLobby() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("worker#1");
        when(profileRepository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.pid()).thenReturn(42L);
        when(workerSocketHandler.isRegistered(profile.getId())).thenReturn(true);

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 30_000L, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.start(profile);
        when(workerSocketHandler.getLastStatusUpdatedAt(profile.getId()))
                .thenReturn(service.getRuntime(profile.getId()).getStartedAt() + 1);

        service.recoverUnexpectedlyStoppedInstances();

        assertSame(process, service.getRuntime(profile.getId()).getProcess());
        assertEquals("running", service.getState(profile.getId()));
        verify(launcher, times(1)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    @Test
    void shouldRequestGracefulWorkerShutdownBeforeWaitingForProcessExit() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("worker#graceful-stop");
        when(profileRepository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.pid()).thenReturn(48L);
        when(workerSocketHandler.requestStop(profile.getId())).thenReturn(true);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 30_000L, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.start(profile);

        service.stop(profile.getId());

        verify(workerSocketHandler).requestStop(profile.getId());
        verify(process).waitFor(5, TimeUnit.SECONDS);
        verify(process, org.mockito.Mockito.never()).destroy();
    }

    @Test
    void shouldGracefullyStopAutomaticAndManuallyStartedWorkersWhenConductorShutsDown() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process automaticProcess = mock(Process.class);
        Process manualProcess = mock(Process.class);
        InstanceProfile automaticProfile = profile("automatic");
        automaticProfile.setAutoStart("on");
        InstanceProfile manualProfile = profile("manual-at-shutdown");
        when(repository.loadAll()).thenReturn(List.of(automaticProfile, manualProfile));
        when(repository.resolvePropertiesPath(automaticProfile))
                .thenReturn(temporaryDirectory.resolve("automatic.properties"));
        when(repository.resolvePropertiesPath(manualProfile))
                .thenReturn(temporaryDirectory.resolve("manual.properties"));
        when(launcher.launch(eq(automaticProfile), any(Path.class), any(Path.class))).thenReturn(automaticProcess);
        when(launcher.launch(eq(manualProfile), any(Path.class), any(Path.class))).thenReturn(manualProcess);
        when(automaticProcess.isAlive()).thenReturn(true);
        when(manualProcess.isAlive()).thenReturn(true);
        when(automaticProcess.pid()).thenReturn(60L);
        when(manualProcess.pid()).thenReturn(61L);
        when(sockets.requestStop(automaticProfile.getId())).thenReturn(true);
        when(sockets.requestStop(manualProfile.getId())).thenReturn(true);
        when(automaticProcess.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(manualProcess.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);

        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);
        service.autoStartInstances();
        service.start(manualProfile);

        service.shutdown();

        verify(sockets).requestStop(automaticProfile.getId());
        verify(sockets).requestStop(manualProfile.getId());
        verify(automaticProcess, org.mockito.Mockito.never()).destroy();
        verify(manualProcess, org.mockito.Mockito.never()).destroy();
        assertEquals("stopped", service.getState(automaticProfile.getId()));
        assertEquals("stopped", service.getState(manualProfile.getId()));

        service.applyAutomaticSchedules();
        service.recoverUnexpectedlyStoppedInstances();
        verify(launcher, times(1)).launch(eq(automaticProfile), any(Path.class), any(Path.class));
        verify(launcher, times(1)).launch(eq(manualProfile), any(Path.class), any(Path.class));
    }

    @Test
    void shouldReportStoppingUntilWorkerHasExited() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("worker#stopping");
        CountDownLatch waitingForExit = new CountDownLatch(1);
        CountDownLatch allowExit = new CountDownLatch(1);
        AtomicReference<BiConsumer<String, String>> restartHandler = new AtomicReference<>();
        doAnswer(invocation -> {
            restartHandler.set(invocation.getArgument(0));
            return null;
        }).when(sockets).setRestartRequestHandler(any());
        when(repository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(sockets.requestStop(profile.getId())).thenReturn(true);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenAnswer(invocation -> {
            waitingForExit.countDown();
            return allowExit.await(5, TimeUnit.SECONDS);
        });
        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);
        service.start(profile);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var stopped = executor.submit(() -> service.stop(profile.getId()));
            try {
                assertTrue(waitingForExit.await(5, TimeUnit.SECONDS));
                assertEquals("stopping", service.getState(profile.getId()));
                assertTrue(service.isRunning(profile.getId()));
                restartHandler.get().accept(profile.getId(), "Shutdown in progress");
                assertEquals("stopping", service.getState(profile.getId()));
            } finally {
                allowExit.countDown();
            }
            stopped.get(5, TimeUnit.SECONDS);
        }
        assertEquals("stopped", service.getState(profile.getId()));
    }

    @Test
    void shouldNotReportStoppedWhenShutdownFails() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("worker#stop-failed");
        when(repository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(false);
        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);
        service.start(profile);

        assertThrows(IllegalStateException.class, () -> service.stop(profile.getId()));
        assertEquals("starting", service.getState(profile.getId()));
        assertSame(process, service.getRuntime(profile.getId()).getProcess());
    }

    @Test
    void restartTransitionsFromStoppingToStartingToRunning() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process oldProcess = mock(Process.class);
        Process newProcess = mock(Process.class);
        InstanceProfile profile = profile("worker#restart-states");
        CountDownLatch waitingForStop = new CountDownLatch(1);
        CountDownLatch allowStop = new CountDownLatch(1);
        CountDownLatch launching = new CountDownLatch(1);
        CountDownLatch allowLaunch = new CountDownLatch(1);
        when(repository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(oldProcess)
                .thenAnswer(invocation -> {
                    launching.countDown();
                    if (!allowLaunch.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Launch timed out");
                    return newProcess;
                });
        when(oldProcess.isAlive()).thenReturn(true);
        when(newProcess.isAlive()).thenReturn(true);
        when(sockets.requestStop(profile.getId())).thenReturn(true);
        when(oldProcess.waitFor(anyLong(), any(TimeUnit.class))).thenAnswer(invocation -> {
            waitingForStop.countDown();
            return allowStop.await(5, TimeUnit.SECONDS);
        });
        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);
        service.start(profile);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var restart = executor.submit(() -> {
                service.restart(profile);
                return null;
            });
            try {
                assertTrue(waitingForStop.await(5, TimeUnit.SECONDS));
                assertEquals("stopping", service.getState(profile.getId()));
                allowStop.countDown();
                assertTrue(launching.await(5, TimeUnit.SECONDS));
                assertEquals("starting", service.getState(profile.getId()));
            } finally {
                allowStop.countDown();
                allowLaunch.countDown();
            }
            restart.get(5, TimeUnit.SECONDS);
        }
        when(sockets.isRegistered(profile.getId())).thenReturn(true);
        when(sockets.getLastStatusMessage(profile.getId())).thenReturn("Waiting for next attempt at 12:00:00");
        assertEquals("starting", service.getState(profile.getId()));
        when(sockets.getLastStatusMessage(profile.getId())).thenReturn(null);
        when(sockets.getLastStatusUpdatedAt(profile.getId()))
                .thenReturn(service.getRuntime(profile.getId()).getStartedAt() + 1);
        when(sockets.getLastWorkerState(profile.getId())).thenReturn("starting", "running");
        assertEquals("starting", service.getState(profile.getId()));
        assertEquals("running", service.getState(profile.getId()));
    }

    @Test
    void shouldReportStartingUntilTheWorkerSendsAStatusUpdate() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("worker#starting");
        when(profileRepository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.pid()).thenReturn(47L);
        when(workerSocketHandler.isRegistered(profile.getId())).thenReturn(true, true, false);

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 30_000L, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.start(profile);
        long startedAt = service.getRuntime(profile.getId()).getStartedAt();
        when(workerSocketHandler.getLastStatusUpdatedAt(profile.getId()))
                .thenReturn(0L, startedAt + 1);

        assertEquals("starting", service.getState(profile.getId()));
        assertEquals("running", service.getState(profile.getId()));
        assertEquals("disconnected", service.getState(profile.getId()));
    }

    @Test
    void shouldRestartWorkerAfterItsProcessExits() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process exitedProcess = mock(Process.class);
        Process replacementProcess = mock(Process.class);
        InstanceProfile profile = profile("worker#2");
        when(profileRepository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class)))
                .thenReturn(exitedProcess, replacementProcess);
        when(exitedProcess.isAlive()).thenReturn(false);
        when(exitedProcess.pid()).thenReturn(43L);
        when(replacementProcess.isAlive()).thenReturn(true);
        when(replacementProcess.pid()).thenReturn(44L);

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 30_000L, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.start(profile);
        service.recoverUnexpectedlyStoppedInstances();

        assertSame(replacementProcess, service.getRuntime(profile.getId()).getProcess());
        verify(launcher, times(2)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    @Test
    void shouldForceAndRestartWorkerAfterARegisteredConnectionIsLost() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process disconnectedProcess = mock(Process.class);
        Process replacementProcess = mock(Process.class);
        InstanceProfile profile = profile("worker#3");
        when(profileRepository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class)))
                .thenReturn(disconnectedProcess, replacementProcess);
        when(disconnectedProcess.isAlive()).thenReturn(true);
        when(disconnectedProcess.pid()).thenReturn(45L);
        when(disconnectedProcess.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(false, true);
        when(replacementProcess.isAlive()).thenReturn(true);
        when(replacementProcess.pid()).thenReturn(46L);
        when(workerSocketHandler.isRegistered(profile.getId())).thenReturn(true, false, false);

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 0, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.start(profile);
        service.recoverUnexpectedlyStoppedInstances();
        service.recoverUnexpectedlyStoppedInstances();
        service.recoverUnexpectedlyStoppedInstances();

        assertSame(replacementProcess, service.getRuntime(profile.getId()).getProcess());
        verify(disconnectedProcess).destroy();
        verify(disconnectedProcess).destroyForcibly();
        verify(launcher, times(2)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    @Test
    void shouldForceAndRelaunchWorkerWhenItRequestsRestart() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process currentProcess = mock(Process.class);
        Process replacementProcess = mock(Process.class);
        InstanceProfile profile = profile("worker#restart");
        when(profileRepository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class)))
                .thenReturn(currentProcess, replacementProcess);
        when(currentProcess.isAlive()).thenReturn(true);
        when(currentProcess.pid()).thenReturn(49L);
        when(currentProcess.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(replacementProcess.isAlive()).thenReturn(true);
        when(replacementProcess.pid()).thenReturn(50L);

        AtomicReference<BiConsumer<String, String>> restartHandler = new AtomicReference<>();
        doAnswer(invocation -> {
            restartHandler.set(invocation.getArgument(0));
            return null;
        }).when(workerSocketHandler).setRestartRequestHandler(any());

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 30_000L, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.start(profile);

        assertNotNull(restartHandler.get());
        restartHandler.get().accept(profile.getId(), "ChromeDriver window is unavailable");
        assertEquals("stopping", service.getState(profile.getId()));

        service.recoverUnexpectedlyStoppedInstances();

        assertSame(replacementProcess, service.getRuntime(profile.getId()).getProcess());
        verify(currentProcess).destroy();
        verify(launcher, times(2)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    @Test
    void shouldStartInstanceWithoutResolvingPropertiesFile() throws Exception {
        ProfileRepository profileRepository = mock(ProfileRepository.class);
        WorkerSocketHandler workerSocketHandler = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        InstanceLogService logService = mock(InstanceLogService.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("worker#without-properties");
        when(launcher.launch(eq(profile), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.pid()).thenReturn(51L);

        ProcessService service = new ProcessService(
                temporaryDirectory.toString(), 30_000L, profileRepository,
                workerSocketHandler, launcher, logService, null);
        service.startWithoutProperties(profile);

        verify(launcher).launch(eq(profile), any(Path.class));
        verify(profileRepository, times(0)).resolvePropertiesPath(profile);
        assertSame(process, service.getRuntime(profile.getId()).getProcess());
    }

    @Test
    void offScheduleLeavesManualStartAndStopUnderUserControl() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("manual");
        when(repository.loadAll()).thenReturn(List.of(profile));
        when(repository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);

        service.autoStartInstances();
        verify(launcher, times(0)).launch(eq(profile), any(Path.class), any(Path.class));
        service.start(profile);
        service.applyAutomaticSchedules();
        assertSame(process, service.getRuntime(profile.getId()).getProcess());
        service.stop(profile.getId());
        service.applyAutomaticSchedules();
        service.recoverUnexpectedlyStoppedInstances();
        verify(launcher, times(1)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    @Test
    void enabledScheduleStartsStopsAndRestartsBasedOnTime() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("scheduled");
        profile.setAutoStart("on");
        when(repository.loadAll()).thenReturn(List.of(profile));
        when(repository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);

        service.autoStartInstances();
        verify(launcher, times(1)).launch(eq(profile), any(Path.class), any(Path.class));
        profile.setAutoStart("00:00-00:00");
        service.applyAutomaticSchedules();
        service.recoverUnexpectedlyStoppedInstances();
        verify(process).destroy();
        verify(launcher, times(1)).launch(eq(profile), any(Path.class), any(Path.class));
        LocalTime now = LocalTime.now();
        profile.setAutoStart(now.minusHours(1).format(DateTimeFormatter.ofPattern("HH:mm")) + "-"
                + now.plusHours(1).format(DateTimeFormatter.ofPattern("HH:mm")));
        service.applyAutomaticSchedules();
        verify(launcher, times(2)).launch(eq(profile), any(Path.class), any(Path.class));
        service.stop(profile.getId());
        service.applyAutomaticSchedules();
        verify(launcher, times(3)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    @Test
    void switchingScheduleOffDoesNotStopOrRestartManagedWorker() throws Exception {
        ProfileRepository repository = mock(ProfileRepository.class);
        WorkerSocketHandler sockets = mock(WorkerSocketHandler.class);
        WorkerProcessLauncher launcher = mock(WorkerProcessLauncher.class);
        Process process = mock(Process.class);
        InstanceProfile profile = profile("disable-schedule");
        profile.setAutoStart("on");
        when(repository.loadAll()).thenReturn(List.of(profile));
        when(repository.resolvePropertiesPath(profile)).thenReturn(temporaryDirectory.resolve("worker.properties"));
        when(launcher.launch(eq(profile), any(Path.class), any(Path.class))).thenReturn(process);
        when(process.isAlive()).thenReturn(true);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(true);
        ProcessService service = new ProcessService(temporaryDirectory.toString(), 30_000L,
                repository, sockets, launcher, mock(InstanceLogService.class), null);

        service.autoStartInstances();
        profile.setAutoStart("off09:00-17:00");
        service.applyAutomaticSchedules();
        assertSame(process, service.getRuntime(profile.getId()).getProcess());
        service.stop(profile.getId());
        service.applyAutomaticSchedules();
        verify(launcher, times(1)).launch(eq(profile), any(Path.class), any(Path.class));
    }

    private InstanceProfile profile(String id) {
        InstanceProfile profile = new InstanceProfile();
        profile.setId(id);
        profile.setProperties("worker.properties");
        return profile;
    }
}
