package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.TimeoutError;
import org.enoch.snark.instance.si.module.consumer.Credentials;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PlaywrightAuthenticatorTest {
    private final Page page = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), mock(BrowserContext.class), page);
    private final PlaywrightLobby lobby = mock(PlaywrightLobby.class);
    private final URI lobbyUrl = URI.create("http://127.0.0.1/lobby/");
    private final URI accountsUrl = URI.create("http://127.0.0.1/lobby/accounts");
    private final URI signInUrl = URI.create("http://127.0.0.1/sign-in");
    private final Credentials credentials = mock(Credentials.class);
    private final PlaywrightAuthenticator.RetryDelay delay = mock(PlaywrightAuthenticator.RetryDelay.class);
    private final PlaywrightAuthenticator authenticator = new PlaywrightAuthenticator(
            session, lobby, lobbyUrl, accountsUrl, signInUrl, "127.0.0.1", delay);

    @Test
    void reusesAuthenticatedSessionAndReturnsActualToken() {
        when(credentials.token()).thenReturn("cached");
        when(lobby.awaitAccountState(lobbyUrl, accountsUrl)).thenReturn(PlaywrightLobby.AccountState.ACCOUNTS);
        when(lobby.readToken(lobbyUrl.toString())).thenReturn("current");

        assertThat(authenticator.authenticate(credentials)).isEqualTo("current");

        var order = inOrder(lobby, page);
        order.verify(lobby).resetPages();
        order.verify(page).navigate(lobbyUrl.toString());
        order.verify(lobby).applyCookies("cached", "127.0.0.1");
        order.verify(page).navigate(accountsUrl.toString());
        order.verify(lobby).awaitAccountState(lobbyUrl, accountsUrl);
        order.verify(lobby).readToken(lobbyUrl.toString());
        verify(lobby, never()).submitCredentials(any(), any());
    }

    @Test
    void expiredTokenRequiresSignInAndConfirmedAccountsPage() {
        when(credentials.token()).thenReturn("expired");
        when(lobby.awaitAccountState(lobbyUrl, accountsUrl))
                .thenReturn(PlaywrightLobby.AccountState.SIGN_IN, PlaywrightLobby.AccountState.ACCOUNTS);
        when(lobby.readToken(lobbyUrl.toString())).thenReturn("renewed");

        assertThat(authenticator.authenticate(credentials)).isEqualTo("renewed");

        var order = inOrder(lobby, page);
        order.verify(lobby).resetPages();
        order.verify(page).navigate(lobbyUrl.toString());
        order.verify(lobby).applyCookies("expired", "127.0.0.1");
        order.verify(page).navigate(accountsUrl.toString());
        order.verify(lobby).awaitAccountState(lobbyUrl, accountsUrl);
        order.verify(lobby).submitCredentials(signInUrl, credentials);
        order.verify(lobby).awaitSignInTransition(signInUrl);
        order.verify(page).navigate(accountsUrl.toString());
        order.verify(lobby).awaitAccountState(lobbyUrl, accountsUrl);
        order.verify(lobby).readToken(lobbyUrl.toString());
    }

    @Test
    void incompleteLoginNeverReturnsToken() {
        when(lobby.awaitAccountState(lobbyUrl, accountsUrl))
                .thenReturn(PlaywrightLobby.AccountState.SIGN_IN, PlaywrightLobby.AccountState.OTHER_LOBBY_PAGE);
        assertThatThrownBy(() -> authenticator.authenticate(credentials))
                .isInstanceOf(IllegalStateException.class).hasMessage("Lobby login failed after 3 attempts")
                .hasCauseInstanceOf(RuntimeException.class)
                .hasRootCauseMessage("Login did not open the lobby accounts page");
        verify(lobby, never()).readToken(anyString());
        verify(lobby, times(3)).submitCredentials(signInUrl, credentials);
    }

    @Test
    void signInTransitionTimeoutIsNotReportedAsSuccess() {
        when(lobby.awaitAccountState(lobbyUrl, accountsUrl)).thenReturn(PlaywrightLobby.AccountState.SIGN_IN);
        TimeoutError error = new TimeoutError("sign in");
        doThrow(error).when(lobby).awaitSignInTransition(signInUrl);

        assertThatThrownBy(() -> authenticator.authenticate(credentials))
                .isInstanceOf(IllegalStateException.class).hasCause(error);
        verify(page, times(3)).navigate(accountsUrl.toString());
        verify(lobby, never()).readToken(anyString());
    }

    @Test
    void transientLoginFailureRetriesAndReturnsConfirmedToken() throws Exception {
        when(lobby.awaitAccountState(lobbyUrl, accountsUrl))
                .thenReturn(PlaywrightLobby.AccountState.SIGN_IN, PlaywrightLobby.AccountState.ACCOUNTS);
        doThrow(new TimeoutError("synthetic timeout")).doNothing()
                .when(lobby).awaitSignInTransition(signInUrl);
        when(lobby.readToken(lobbyUrl.toString())).thenReturn("confirmed");

        assertThat(authenticator.authenticate(credentials)).isEqualTo("confirmed");

        verify(lobby, times(2)).resetPages();
        verify(delay).await();
        verify(lobby).readToken(lobbyUrl.toString());
    }

    @Test
    void interruptedRetryPreservesInterruptAndStopsFurtherAttempts() throws Exception {
        when(lobby.awaitAccountState(lobbyUrl, accountsUrl)).thenReturn(PlaywrightLobby.AccountState.SIGN_IN);
        doThrow(new TimeoutError("synthetic timeout")).when(lobby).awaitSignInTransition(signInUrl);
        doThrow(new InterruptedException("stop")).when(delay).await();

        try {
            assertThatThrownBy(() -> authenticator.authenticate(credentials))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("Interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            verify(lobby, times(1)).resetPages();
        } finally {
            Thread.interrupted();
        }
    }
}
