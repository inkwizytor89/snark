package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.instance.si.module.consumer.gi.GameStateReader;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserReadSession;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.ColonyReader;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader;
import org.enoch.snark.instance.si.module.consumer.gi.EventFleetReader;
import org.enoch.snark.instance.si.module.consumer.gi.MessageActions;
import org.enoch.snark.instance.si.module.consumer.gi.MessageReader;
import org.enoch.snark.instance.si.module.consumer.gi.HighScoreReader;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.FleetRecall;
import org.enoch.snark.instance.si.module.consumer.gi.GalaxyOperations;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyActions;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;

final class PlaywrightSession implements AutoCloseable {
    private final Thread owner;
    private final Playwright playwright;
    private final Browser browser;
    private final BrowserContext context;
    private final Page page;
    private boolean closed;
    private BrowserActionAttempt commandAttempt;

    PlaywrightSession(Playwright playwright, Browser browser, BrowserContext context, Page page) {
        this.owner = Thread.currentThread();
        this.playwright = playwright;
        this.browser = browser;
        this.context = context;
        this.page = page;
    }

    Page page() {
        requireOpen();
        return page;
    }

    BrowserContext context() {
        requireOpen();
        return context;
    }

    GameStateReader gameState(Page gamePage) {
        if (context() != gamePage.context()) {
            throw new IllegalArgumentException("Game page does not belong to this session");
        }

        return new GameStateReader(new PlaywrightNode(this, gamePage.locator("html")));
    }

    GIUrl gameUrl(Page gamePage, String baseUrl) {
        return new GIUrl(new PlaywrightGamePage(this, gamePage, baseUrl));
    }

    BrowserReadSession gameReader(Page gamePage, String baseUrl) {
        GIUrl url = gameUrl(gamePage, baseUrl);
        ColonyReader colonies = new PlaywrightColonyReader(this, gamePage);
        EmpireReader empire = new PlaywrightEmpireReader(this, gamePage, baseUrl);
        EventFleetReader events = new PlaywrightEventFleetReader(this, gamePage);
        MessageReader messages = new PlaywrightMessageReader(this, gamePage, baseUrl);
        HighScoreReader highScores = new PlaywrightHighScoreReader(this, gamePage, url);
        AnomalyReader anomalies = new PlaywrightAnomalyReader(this, gamePage);
        return new BrowserReadSession() {
            @Override
            public GIUrl url() {
                return url;
            }

            @Override
            public ColonyReader colonies() {
                return colonies;
            }

            @Override
            public EmpireReader empire() {
                return empire;
            }

            @Override
            public EventFleetReader eventFleets() {
                return events;
            }

            @Override
            public MessageReader messageReader() {
                return messages;
            }

            @Override
            public HighScoreReader highScores() {
                return highScores;
            }

            @Override
            public AnomalyReader anomalies() {
                return anomalies;
            }
        };
    }

    BrowserActionSession gameActions(Page gamePage, String baseUrl) {
        BrowserReadSession reader = gameReader(gamePage, baseUrl);
        TechnologyActions technologies = new PlaywrightTechnologyActions(this, gamePage);
        MessageActions messages = new PlaywrightMessageActions(this, gamePage);
        FleetActions fleets = new PlaywrightFleetActions(this, gamePage);
        FleetRecall recalls = new PlaywrightFleetRecall(this, new PlaywrightEventFleetReader(this, gamePage), gamePage);
        GalaxyOperations galaxy = new PlaywrightGalaxyOperations(this, gamePage);
        AnomalyActions anomalyActions = new PlaywrightAnomalyActions(this, gamePage);
        return new BrowserActionSession() {
            @Override
            public BrowserActionAttempt beginCommand() {
                requireOpen();
                if (commandAttempt != null) {
                    throw new IllegalStateException("A browser command is already running");
                }
                commandAttempt = new BrowserActionAttempt();
                return commandAttempt;
            }

            @Override
            public void requireActiveCommand() {
                PlaywrightSession.this.requireActiveCommand();
            }

            @Override
            public void endCommand() {
                requireActiveCommand();
                commandAttempt = null;
            }

            @Override
            public TechnologyActions technologies() {
                requireActiveCommand();
                return technologies;
            }

            @Override
            public MessageActions messages() {
                requireActiveCommand();
                return messages;
            }

            @Override
            public FleetActions fleets() {
                requireActiveCommand();
                return fleets;
            }

            @Override
            public FleetRecall recalls() {
                requireActiveCommand();
                return recalls;
            }

            @Override
            public GalaxyOperations galaxy() {
                requireActiveCommand();
                return galaxy;
            }

            @Override
            public AnomalyActions anomalyActions() {
                requireActiveCommand();
                return anomalyActions;
            }

            @Override
            public GIUrl url() {
                return reader.url();
            }

            @Override
            public ColonyReader colonies() {
                return reader.colonies();
            }

            @Override
            public EmpireReader empire() {
                return reader.empire();
            }

            @Override
            public EventFleetReader eventFleets() {
                return reader.eventFleets();
            }

            @Override
            public MessageReader messageReader() {
                return reader.messageReader();
            }

            @Override
            public HighScoreReader highScores() {
                return reader.highScores();
            }

            @Override
            public AnomalyReader anomalies() {
                return reader.anomalies();
            }
        };
    }

    void requireActiveCommand() {
        requireOpen();
        if (commandAttempt == null) {
            throw new IllegalStateException("Browser action attempted outside a command");
        }
    }

    void markActionAttempted(String action) {
        requireActiveCommand();
        commandAttempt.mark(action);
    }

    BrowserActionAttempt currentCommand() {
        requireActiveCommand();
        return commandAttempt;
    }

    @Override
    public void close() {
        requireOwner();
        if (closed) {
            return;
        }
        closed = true;
        Throwable failure = closeResources(null, context::close, browser::close, playwright::close);
        if (failure instanceof RuntimeException exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    private void requireOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Playwright session must be used on its owner thread");
        }
    }

    private void requireOpen() {
        requireOwner();
        if (closed) {
            throw new IllegalStateException("Playwright session is closed");
        }
    }

    static Throwable closeResources(Throwable failure, Runnable... closeActions) {
        for (Runnable closeAction : closeActions) {
            try {
                closeAction.run();
            } catch (RuntimeException | Error closeFailure) {
                if (failure == null) {
                    failure = closeFailure;
                } else if (failure != closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
        }
        return failure;
    }
}
