package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.snark.common.HashDecoder;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.si.module.consumer.Credentials;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserWindowUnavailableException;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.*;

public final class PlaywrightGameSession implements AutoCloseable {
    private final PlaywrightSession session;
    private final WorkerLifecycle lifecycle;
    private final PlaywrightLobby lobby;
    private final PlaywrightAuthenticator authenticator;
    private final URI lobbyUrl;
    private Page game;
    private BrowserActionSession actions;
    private URI server;

    PlaywrightGameSession(PlaywrightSession session, WorkerLifecycle lifecycle) {
        this(session, lifecycle, URI.create(LOBBY_URL), URI.create(LOBBY_WITH_ACCOUNTS), URI.create(SIGN_IN_PAGE));
    }

    PlaywrightGameSession(PlaywrightSession session, WorkerLifecycle lifecycle,
                          URI lobbyUrl, URI accountsUrl, URI signInUrl) {
        this.session = Objects.requireNonNull(session, "session");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.lobbyUrl = Objects.requireNonNull(lobbyUrl, "lobbyUrl");
        lobby = new PlaywrightLobby(session);
        authenticator = new PlaywrightAuthenticator(session, lobby, lobbyUrl, accountsUrl,
                signInUrl, lobbyUrl.getHost());
    }

    public String connectIfNeeded(Credentials credentials) {
        Objects.requireNonNull(credentials, "credentials");
        if (game != null) {
            if (game.isClosed()) throw new BrowserWindowUnavailableException("The game browser window was closed");
            String url = game.url();
            if (isServerUrl(url)) return null;
            if (url != null && !url.isBlank() && !url.equals("about:blank")
                    && !isSameOrigin(URI.create(url), lobbyUrl)) {
                throw new IllegalStateException("Game page navigated outside the expected server and lobby");
            }
            if (url != null && isSameOrigin(URI.create(url), lobbyUrl)) {
                long seconds = credentials.restartDuration().getSeconds();
                lifecycle.notifyLoggedOutAndWaiting(lifecycle.buildRetryMessage(LocalDateTime.now().plusSeconds(seconds)));
                try {
                    TimeUnit.SECONDS.sleep(seconds);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting to reconnect", exception);
                }
                lifecycle.notifyStarting();
            }
            game = null;
            actions = null;
        }
        String[] details = HashDecoder.decode(credentials.hash()).split(";", 2);
        if (details.length != 2 || details[0].isBlank() || details[1].isBlank()) {
            throw new IllegalArgumentException("Invalid game server configuration");
        }
        URI expected = URI.create(details[1]);
        if (expected.getHost() == null || expected.getUserInfo() != null
                || !("http".equalsIgnoreCase(expected.getScheme()) || "https".equalsIgnoreCase(expected.getScheme()))) {
            throw new IllegalArgumentException("Invalid game server URL");
        }
        String token = authenticator.authenticate(credentials);
        Page newGame = lobby.openServer(details[0], expected);
        game = newGame;
        server = expected;
        actions = session.gameActions(newGame, details[1]);
        return token;
    }

    public BrowserActionSession actions() {
        if (actions == null || game == null || game.isClosed()) {
            throw new BrowserWindowUnavailableException("The game browser window is unavailable");
        }
        return actions;
    }

    public boolean isAttacked() {
        actions();
        Locator alert = game.locator("#attack_alert");
        alert.first().waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED));
        if (alert.count() != 1) throw new IllegalStateException("Game attack indicator is unavailable");
        String classes = alert.getAttribute("class");
        if (classes == null) throw new IllegalStateException("Game attack indicator has no state");
        return classes.contains("soon");
    }

    public boolean isWindowAvailable() {
        return !session.page().isClosed() && (game == null || !game.isClosed());
    }

    private boolean isServerUrl(String value) {
        if (value == null || value.isBlank() || server == null) return false;
        return isSameOrigin(URI.create(value), server);
    }

    private static boolean isSameOrigin(URI first, URI second) {
        return first.getHost() != null && first.getScheme() != null && first.getUserInfo() == null
                && first.getScheme().equalsIgnoreCase(second.getScheme())
                && first.getHost().equalsIgnoreCase(second.getHost())
                && port(first) == port(second);
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }

    @Override
    public void close() {
        session.close();
    }
}
