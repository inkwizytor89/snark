package org.enoch.snark.instance.si.module.consumer;

import lombok.RequiredArgsConstructor;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.action.command.*;

import org.enoch.snark.common.RunningProcessor;
import org.enoch.common.time.Duration;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserWindowUnavailableException;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightGameSession;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightSessionFactory;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.action.processor.CommandProcessor;
import org.enoch.common.type.UrlComponent;

import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.GF_TOKEN_PRODUCTION;

/**
 * See {@code doc/domain/thread/consumer.md} for the thread's behavior and configuration.
 */
@RequiredArgsConstructor
public class ConsumerThread extends AbstractThread implements Credentials {

    private ConsumerDefinition config;

    private final CommandProcessor processor;
    private final CacheEntryRepository cacheEntryRepository;
    private final WorkerLifecycle workerLifecycle;
    private final ConfigRepository configRepository;
    private final PlaywrightSessionFactory playwrightFactory;

    private CommandDeque commandDeque;
    private final RunningProcessor runningProcessor = new RunningProcessor();

    private PlaywrightGameSession playwrightSession;
    private boolean headless;
    private final Object shutdownLock = new Object();
    private boolean closing;

    private Duration restartPause = new Duration("300S");
    private boolean isRunning = true;

    @Override
    protected boolean shouldWaitForDeque() {
        return false;
    }

    public synchronized boolean isRunning() {
        return isRunning;
    }

    @Override
    protected void onStart() {
        config = new ConsumerDefinition();
        config.update(configRepository.findByThread_Module_NameAndThread_Name(
                threadEntity.module.name, "main"));
        config.update(threadEntity.configs);
        String backend = config.getBrowserBackend();
        if (!"playwright".equalsIgnoreCase(backend)) {
            throw new IllegalArgumentException("Unsupported consumer browser backend: " + backend
                    + "; set browser_backend to playwright");
        }
        String headlessValue = config.getHeadless();
        if (!"true".equalsIgnoreCase(headlessValue) && !"false".equalsIgnoreCase(headlessValue)) {
            throw new IllegalArgumentException("Invalid consumer headless value: " + headlessValue);
        }
        headless = Boolean.parseBoolean(headlessValue);
    }

    @Override
    public void onStep() {
        try {
            startPlaywrightIfNeeded();
            registerDequeIfNeeded();
            Core.isSomethingAttacking = playwrightSession.isAttacked();
            AbstractCommand pool = commandDeque.pool();

            resolve(pool);
        } catch (Throwable e) {
            e.printStackTrace();
            terminateIfBrowserWindowWasLost(e);
        } finally {
            if (commandDeque != null) {
                commandDeque.release();
                if(!commandDeque.isEmpty()) pause.update("0S");
            }
        }
    }

    private void startPlaywrightIfNeeded() {
        if (playwrightSession == null) {
            playwrightSession = playwrightFactory.createGameSession(headless, workerLifecycle);
        }
        String cachedToken = token();
        String currentToken = playwrightSession.connectIfNeeded(this);
        if (currentToken != null && !currentToken.equals(cachedToken)) {
            cacheEntryRepository.setValue(GF_TOKEN_PRODUCTION, currentToken);
        }
        if (currentToken != null && commandDeque != null) {
            workerLifecycle.notifyRunning();
        }
    }

    private void terminateIfBrowserWindowWasLost(Throwable failure) {
        if (isStopping()) {
            return;
        }
        if (failure instanceof BrowserWindowUnavailableException
                || (playwrightSession != null && !playwrightSession.isWindowAvailable())) {
            workerLifecycle.terminate("ConsumerThread lost its browser window");
        }
    }

    @Override
    protected void onStop() {
        synchronized (shutdownLock) {
            closing = true;
        }
        boolean interrupted = Thread.interrupted();
        try {
            closeBrowser();
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public void interruptUnlessClosing(Runnable interrupt) {
        synchronized (shutdownLock) {
            // Playwright cleanup must not be interrupted once it starts.
            if (!closing) {
                interrupt.run();
            }
        }
    }

    private void closeBrowser() {
        if (playwrightSession != null) {
            playwrightSession.close();
        }
    }

    private void registerDequeIfNeeded() {
        if(commandDeque != null) return;
        commandDeque = new CommandDeque();
        commandDeque.push(new LoadColoniesCommand());
//        commandDeque.push(new ReadMessageCommand());
        commandDeque.push(new UpdateFleetEventsCommand());
        commandDeque.push(new UpdateResearchCommand());

        if(!colonyRepository.findAll().isEmpty()) {
            expressionService.evaluateCoordinates(config.getSource()).stream()
                    .map(PlanetData::getColony)
                    .forEach(colony -> commandDeque.push(new OpenPageCommand(UrlComponent.FLEETDISPATCH, colony)
                            .sourceHash(this.getClass().getSimpleName())));
        }
        core.register(commandDeque);
    }

    private synchronized void resolve(AbstractCommand command) {
        if(command == null) return;
        CommandExecution.resolve(command, playwrightSession.actions(), processor, commandDeque);
    }

    @Override
    public String login() {
        return config.getLogin();
    }

    @Override
    public String password() {
        return config.getPassword();
    }

    @Override
    public String token() {
        return cacheEntryRepository.getValue(GF_TOKEN_PRODUCTION);
    }

    @Override
    public String hash() {
        return config.getHash();
    }

    @Override
    public Duration restartDuration() {
        restartPause.update(config.getRestartDuration());
        return restartPause;
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        return config.threadConfiguration(threadEntity.name, threadEntity.module.name);
    }
}
