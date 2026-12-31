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
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.GISession;
import org.enoch.snark.instance.si.module.consumer.gi.GISessionFactory;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserWindowUnavailableException;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightGameSession;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightSessionFactory;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.action.processor.CommandProcessor;
import org.enoch.common.type.UrlComponent;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import static org.enoch.snark.instance.si.module.consumer.gi.SessionGIR.GF_TOKEN_PRODUCTION;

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
    private final GISessionFactory sessionFactory;
    private final PlaywrightSessionFactory playwrightFactory;

    private CommandDeque commandDeque;
    private final RunningProcessor runningProcessor = new RunningProcessor();

    private Wd wd;
    private GISession session;
    private PlaywrightGameSession playwrightSession;
    private boolean usePlaywright;
    private boolean headless;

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
        if ("playwright".equalsIgnoreCase(backend)) usePlaywright = true;
        else if (!"selenium".equalsIgnoreCase(backend)) {
            throw new IllegalArgumentException("Invalid consumer browser backend: " + backend);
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
            if (usePlaywright) startPlaywrightIfNeeded();
            else startGiSessionIfNeeded();
            registerDequeIfNeeded();
            Core.isSomethingAttacking = usePlaywright ? playwrightSession.isAttacked() : isSomethingAttacking();
            AbstractCommand pool = commandDeque.pool();

            resolve(pool);
        } catch (org.openqa.selenium.TimeoutException e) {
            System.err.println("TimeoutException znowu");
            System.err.println(e);
            terminateIfBrowserWindowWasLost(e);
        } catch (WebDriverException e) {
            System.err.println("WebDriver interrupted "+e.getClass().getName()+": "+e.getMessage());
            System.err.println(e);
            terminateIfBrowserWindowWasLost(e);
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

    private void startGiSessionIfNeeded() {
        if(session == null) {
            session = sessionFactory.create(config.getWebdriverPath(), workerLifecycle);
            wd = session.getWd();
        }
        wd.setHash(config.getHash());

        if(!session.isNeededToRestart()) return;

        String cachedLobbyToken = token();
        String currentLobbyToken = session.openNewServerSession(this);
        if(!currentLobbyToken.equals(cachedLobbyToken))
            cacheEntryRepository.setValue(GF_TOKEN_PRODUCTION, currentLobbyToken);
    }

    private void terminateIfBrowserWindowWasLost(Throwable failure) {
        if (isStopping()) {
            return;
        }
        if (failure instanceof BrowserWindowUnavailableException
                || (wd != null && !wd.isDriverAlive())
                || (session != null && !session.isActiveServerWindowAvailable())
                || (playwrightSession != null && !playwrightSession.isWindowAvailable())) {
            workerLifecycle.terminate("ConsumerThread lost its browser window");
        }
    }

    @Override
    protected void onStop() {
        closeBrowser();
    }

    private void closeBrowser() {
        if (playwrightSession != null) {
            playwrightSession.close();
            return;
        }
        System.out.println("[SHUTDOWN][CONSUMER] Closing browser; driver initialized=" + (wd != null));
        if (wd == null) {
            return;
        }
        try {
            wd.closeWebDriver();
        } catch (RuntimeException e) {
            System.err.println("[SHUTDOWN][CONSUMER] Browser close failed: " + e.getMessage());
            e.printStackTrace(System.err);
            throw e;
        }
        System.out.println("[SHUTDOWN][CONSUMER] Browser close completed");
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

    private boolean isSomethingAttacking() {
        try {
            WebElement attack_alert = wd.getWebDriver().findElement(By.id("attack_alert"));
            if(attack_alert.getAttribute("class").contains("soon")) {
                return true;
            }
        } catch (Exception e) {
//            e.printStackTrace();
        }
        return false;
    }

    private synchronized void resolve(AbstractCommand command) {
        if(command == null) return;
        if (usePlaywright) {
            CommandExecution.resolve(command, playwrightSession.actions(), processor, commandDeque);
            return;
        }
        BrowserActionAttempt attempt = wd.beginCommand();
        CommandExecution.resolve(command, attempt, () -> processor.execute(wd, command), wd::endCommand, commandDeque);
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
