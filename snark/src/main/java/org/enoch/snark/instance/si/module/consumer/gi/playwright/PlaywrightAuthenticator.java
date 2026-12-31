package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.PlaywrightException;
import lombok.extern.slf4j.Slf4j;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserWindowUnavailableException;
import org.enoch.snark.instance.si.module.consumer.Credentials;

import java.net.URI;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

@Slf4j
final class PlaywrightAuthenticator {
    private static final int MAX_ATTEMPTS = 3;
    private final PlaywrightSession session;
    private final PlaywrightLobby lobby;
    private final URI lobbyUrl;
    private final URI accountsUrl;
    private final URI signInUrl;
    private final String cookieDomain;
    private final RetryDelay retryDelay;

    PlaywrightAuthenticator(PlaywrightSession session, PlaywrightLobby lobby, URI lobbyUrl,
                            URI accountsUrl, URI signInUrl, String cookieDomain) {
        this(session, lobby, lobbyUrl, accountsUrl, signInUrl, cookieDomain,
                () -> TimeUnit.SECONDS.sleep(1));
    }

    PlaywrightAuthenticator(PlaywrightSession session, PlaywrightLobby lobby, URI lobbyUrl,
                            URI accountsUrl, URI signInUrl, String cookieDomain, RetryDelay retryDelay) {
        this.session = Objects.requireNonNull(session, "session");
        this.lobby = Objects.requireNonNull(lobby, "lobby");
        this.lobbyUrl = Objects.requireNonNull(lobbyUrl, "lobbyUrl");
        this.accountsUrl = Objects.requireNonNull(accountsUrl, "accountsUrl");
        this.signInUrl = Objects.requireNonNull(signInUrl, "signInUrl");
        this.cookieDomain = Objects.requireNonNull(cookieDomain, "cookieDomain");
        this.retryDelay = Objects.requireNonNull(retryDelay, "retryDelay");
    }

    String authenticate(Credentials credentials) {
        Objects.requireNonNull(credentials, "credentials");
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("Interrupted before lobby login");
            }
            try {
                return authenticateOnce(credentials);
            } catch (PlaywrightException | LoginNotConfirmedException failure) {
                if (session.page().isClosed()) {
                    throw new BrowserWindowUnavailableException("The lobby browser window was closed", failure);
                }
                if (attempt == MAX_ATTEMPTS) {
                    throw new IllegalStateException("Lobby login failed after " + MAX_ATTEMPTS + " attempts", failure);
                }
                log.warn("Lobby login attempt {} failed ({}); retrying", attempt, failure.getClass().getSimpleName());
                try {
                    retryDelay.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting to retry lobby login", interrupted);
                }
            }
        }
        throw new IllegalStateException("Lobby login did not complete");
    }

    private String authenticateOnce(Credentials credentials) {
        lobby.resetPages();
        lobby.applyCookies(credentials.token(), cookieDomain);
        session.page().navigate(lobbyUrl.toString());
        session.page().navigate(accountsUrl.toString());
        if (lobby.awaitAccountState(lobbyUrl, accountsUrl) != PlaywrightLobby.AccountState.ACCOUNTS) {
            lobby.submitCredentials(signInUrl, credentials);
            lobby.awaitSignInTransition(signInUrl);
            session.page().navigate(accountsUrl.toString());
            if (lobby.awaitAccountState(lobbyUrl, accountsUrl) != PlaywrightLobby.AccountState.ACCOUNTS) {
                throw new LoginNotConfirmedException();
            }
        }
        return lobby.readToken(lobbyUrl.toString());
    }

    @FunctionalInterface
    interface RetryDelay {
        void await() throws InterruptedException;
    }

    private static final class LoginNotConfirmedException extends RuntimeException {
        private LoginNotConfirmedException() {
            super("Login did not open the lobby accounts page");
        }
    }
}
