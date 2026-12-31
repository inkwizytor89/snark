package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.Cookie;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserWindowUnavailableException;
import org.enoch.snark.instance.si.module.consumer.Credentials;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightLobbyTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page lobby = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, lobby);
    private final PlaywrightLobby workflow = new PlaywrightLobby(session);

    @Test
    void appliesTokenAndConsentToTheSessionContext() {
        workflow.applyCookies("synthetic-token", ".fixture.test");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Cookie>> captor = ArgumentCaptor.forClass(List.class);
        verify(context).addCookies(captor.capture());
        List<Cookie> cookies = captor.getValue();
        assertThat(cookies).hasSize(2);
        assertThat(cookies.get(0).name).isEqualTo(GF_TOKEN_PRODUCTION);
        assertThat(cookies.get(0).value).isEqualTo("synthetic-token");
        assertThat(cookies.get(0).domain).isEqualTo(".fixture.test");
        assertThat(cookies.get(1).name).isEqualTo(GF_COOKIE_CONSENT);
        assertThat(cookies.get(1).value).isEqualTo(GF_COOKIE_CONSENT_YES);
        assertThat(cookies.get(1).domain).isEqualTo(GF_COOKIE_DOMAIN);
        assertThat(cookies).allSatisfy(cookie -> assertThat(cookie.path).isEqualTo("/"));
        assertThat(cookies.get(1).expires)
                .isGreaterThan(ZonedDateTime.now(ZoneOffset.UTC).plusYears(99).toEpochSecond());
    }

    @Test
    void omitsAbsentTokenButStillAppliesConsent() {
        workflow.applyCookies(null, "127.0.0.1");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Cookie>> captor = ArgumentCaptor.forClass(List.class);
        verify(context).addCookies(captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(cookie -> {
            assertThat(cookie.name).isEqualTo(GF_COOKIE_CONSENT);
            assertThat(cookie.domain).isEqualTo(GF_COOKIE_DOMAIN);
            assertThat(cookie.expires)
                    .isGreaterThan(ZonedDateTime.now(ZoneOffset.UTC).plusYears(99).toEpochSecond());
        });
    }

    @Test
    void missingTokenFailsExplicitly() {
        when(context.cookies("http://127.0.0.1/lobby")).thenReturn(List.of());
        assertThatThrownBy(() -> workflow.readToken("http://127.0.0.1/lobby"))
                .isInstanceOf(IllegalStateException.class).hasMessage("Lobby token cookie is missing");
    }

    @Test
    void readsTokenOnlyFromCookiesAvailableToLobby() {
        when(context.cookies("http://127.0.0.1/lobby")).thenReturn(List.of(
                new Cookie("other", "value"), new Cookie(GF_TOKEN_PRODUCTION, "synthetic-token")));
        assertThat(workflow.readToken("http://127.0.0.1/lobby")).isEqualTo("synthetic-token");
    }

    @Test
    void submitsBothCredentialsInOrderWithoutDeclaringLoginSuccess() {
        Credentials credentials = mock(Credentials.class);
        when(credentials.login()).thenReturn("synthetic-login");
        when(credentials.password()).thenReturn("synthetic-password");
        Locator login = mock(Locator.class);
        Locator next = mock(Locator.class);
        Locator password = mock(Locator.class);
        Locator signIn = mock(Locator.class);
        when(lobby.locator("#" + LOGIN_INPUT)).thenReturn(login);
        when(lobby.locator("#" + LOGIN_BUTTON)).thenReturn(next);
        when(lobby.locator("#" + PASSWORD_INPUT)).thenReturn(password);
        when(lobby.locator("#" + PASSWORD_BUTTON)).thenReturn(signIn);

        workflow.submitCredentials(URI.create("http://127.0.0.1/sign-in"), credentials);

        var order = inOrder(lobby, login, next, password, signIn);
        order.verify(lobby).navigate("http://127.0.0.1/sign-in");
        order.verify(lobby).locator("#" + LOGIN_INPUT);
        order.verify(login).fill("synthetic-login");
        order.verify(lobby).locator("#" + LOGIN_BUTTON);
        order.verify(next).click();
        order.verify(lobby).locator("#" + PASSWORD_INPUT);
        order.verify(password).fill("synthetic-password");
        order.verify(lobby).locator("#" + PASSWORD_BUTTON);
        order.verify(signIn).click();
        verifyNoInteractions(context);
    }

    @Test
    void failedSignInClickPropagatesWithoutReadingToken() {
        Credentials credentials = mock(Credentials.class);
        when(credentials.login()).thenReturn("synthetic-login");
        when(credentials.password()).thenReturn("synthetic-password");
        Locator login = mock(Locator.class);
        Locator next = mock(Locator.class);
        Locator password = mock(Locator.class);
        Locator signIn = mock(Locator.class);
        when(lobby.locator("#" + LOGIN_INPUT)).thenReturn(login);
        when(lobby.locator("#" + LOGIN_BUTTON)).thenReturn(next);
        when(lobby.locator("#" + PASSWORD_INPUT)).thenReturn(password);
        when(lobby.locator("#" + PASSWORD_BUTTON)).thenReturn(signIn);
        doThrow(new PlaywrightException("sign in failed")).when(signIn).click();

        assertThatThrownBy(() -> workflow.submitCredentials(URI.create("http://127.0.0.1/sign-in"), credentials))
                .isInstanceOf(PlaywrightException.class).hasMessage("sign in failed");
        verifyNoInteractions(context);
    }

    @Test
    void waitsForPopupAndReturnsThePageAtTheExpectedGameOrigin() {
        Locator rows = mock(Locator.class);
        Locator filtered = mock(Locator.class);
        Locator row = mock(Locator.class);
        Locator button = mock(Locator.class);
        Page popup = mock(Page.class);
        when(popup.isClosed()).thenReturn(false);
        when(popup.url()).thenReturn("https://game.fixture.test/game?x=1");
        when(lobby.locator("div[role='row']")).thenReturn(rows);
        when(rows.filter(any(Locator.FilterOptions.class))).thenReturn(filtered);
        when(filtered.first()).thenReturn(row);
        when(row.locator("button")).thenReturn(button);
        when(lobby.waitForPopup(any(Page.WaitForPopupOptions.class), any(Runnable.class)))
                .thenAnswer(invocation -> {
                    invocation.<Runnable>getArgument(1).run();
                    return popup;
                });
        when(context.pages()).thenReturn(List.of(lobby, popup));
        doAnswer(invocation -> {
            assertThat(invocation.<BooleanSupplier>getArgument(0).getAsBoolean()).isTrue();
            return null;
        }).when(context).waitForCondition(any(BooleanSupplier.class),
                any(BrowserContext.WaitForConditionOptions.class));

        assertThat(workflow.openServer("Synthetic universe", URI.create("https://game.fixture.test/game")))
                .isSameAs(popup);

        ArgumentCaptor<Locator.FilterOptions> filter = ArgumentCaptor.forClass(Locator.FilterOptions.class);
        verify(rows).filter(filter.capture());
        assertThat(filter.getValue().hasText).isEqualTo("Synthetic universe");
        verify(button).click();
        ArgumentCaptor<Page.WaitForPopupOptions> popupOptions =
                ArgumentCaptor.forClass(Page.WaitForPopupOptions.class);
        verify(lobby).waitForPopup(popupOptions.capture(), any(Runnable.class));
        assertThat(popupOptions.getValue().timeout).isEqualTo(60_000);
        ArgumentCaptor<BrowserContext.WaitForConditionOptions> waitOptions =
                ArgumentCaptor.forClass(BrowserContext.WaitForConditionOptions.class);
        verify(context).waitForCondition(any(BooleanSupplier.class), waitOptions.capture());
        assertThat(waitOptions.getValue().timeout).isEqualTo(60_000);
    }

    @Test
    void rejectsInvalidServerBeforeAnyBrowserInteraction() {
        assertThatThrownBy(() -> workflow.openServer("fixture", URI.create("file:///game")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> workflow.openServer("", URI.create("https://fixture.test")))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(lobby);
    }

    @Test
    void popupTimeoutDoesNotReportTheStillOpenLobbyAsLost() {
        stubServerButton();
        TimeoutError timeout = new TimeoutError("no popup");
        when(lobby.waitForPopup(any(Page.WaitForPopupOptions.class), any(Runnable.class)))
                .thenThrow(timeout);

        assertThatThrownBy(() -> workflow.openServer("fixture", URI.create("https://fixture.test")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The game server browser tab did not open").hasCause(timeout);
    }

    @Test
    void waitsForTheGamePageWhenTheIntermediatePopupCloses() {
        stubServerButton();
        Page intermediate = mock(Page.class);
        Page unrelated = mock(Page.class);
        Page game = mock(Page.class);
        when(lobby.waitForPopup(any(Page.WaitForPopupOptions.class), any(Runnable.class))).thenReturn(intermediate);
        when(intermediate.isClosed()).thenReturn(true);
        when(unrelated.isClosed()).thenReturn(false);
        when(unrelated.url()).thenReturn("https://fixture.test.evil/game");
        when(game.isClosed()).thenReturn(false);
        when(game.url()).thenReturn("https://fixture.test/game");
        when(context.pages()).thenReturn(List.of(lobby, intermediate, unrelated), List.of(lobby, game));
        doAnswer(invocation -> {
            BooleanSupplier ready = invocation.getArgument(0);
            assertThat(ready.getAsBoolean()).isFalse();
            assertThat(ready.getAsBoolean()).isTrue();
            return null;
        }).when(context).waitForCondition(any(BooleanSupplier.class),
                any(BrowserContext.WaitForConditionOptions.class));

        assertThat(workflow.openServer("fixture", URI.create("https://fixture.test"))).isSameAs(game);
        verify(intermediate, never()).close();
    }

    @Test
    void waitsForAccountsContentBeforeReportingAuthenticated() {
        URI lobbyUrl = URI.create("http://127.0.0.1/lobby/");
        URI accounts = URI.create("http://127.0.0.1/lobby/accounts");
        Locator accountList = mock(Locator.class);
        Locator login = mock(Locator.class);
        when(lobby.url()).thenReturn(accounts.toString());
        when(lobby.locator("#myAccounts")).thenReturn(accountList);
        when(accountList.count()).thenReturn(0, 1);
        when(lobby.locator("#" + LOGIN_INPUT)).thenReturn(login);
        doAnswer(invocation -> {
            BooleanSupplier ready = invocation.getArgument(0);
            assertThat(ready.getAsBoolean()).isFalse();
            assertThat(ready.getAsBoolean()).isTrue();
            return null;
        }).when(context).waitForCondition(any(BooleanSupplier.class), any(BrowserContext.WaitForConditionOptions.class));

        assertThat(workflow.awaitAccountState(lobbyUrl, accounts)).isEqualTo(PlaywrightLobby.AccountState.ACCOUNTS);
        ArgumentCaptor<BrowserContext.WaitForConditionOptions> options =
                ArgumentCaptor.forClass(BrowserContext.WaitForConditionOptions.class);
        verify(context).waitForCondition(any(BooleanSupplier.class), options.capture());
        assertThat(options.getValue().timeout).isEqualTo(60_000);
    }

    @Test
    void distinguishesSignInAndOtherLobbyPages() {
        URI lobbyUrl = URI.create("http://127.0.0.1/lobby/");
        URI accounts = URI.create("http://127.0.0.1/lobby/accounts");
        Locator login = mock(Locator.class);
        when(lobby.locator("#" + LOGIN_INPUT)).thenReturn(login);
        when(lobby.url()).thenReturn("http://127.0.0.1/sign-in", lobbyUrl.toString());
        when(login.isVisible()).thenReturn(true);
        doAnswer(invocation -> {
            assertThat(invocation.<BooleanSupplier>getArgument(0).getAsBoolean()).isTrue();
            return null;
        }).when(context).waitForCondition(any(BooleanSupplier.class), any(BrowserContext.WaitForConditionOptions.class));

        assertThat(workflow.awaitAccountState(lobbyUrl, accounts)).isEqualTo(PlaywrightLobby.AccountState.SIGN_IN);
        assertThat(workflow.awaitAccountState(lobbyUrl, accounts)).isEqualTo(PlaywrightLobby.AccountState.OTHER_LOBBY_PAGE);
    }

    @Test
    void rejectsAccountsOnDifferentOrigin() {
        assertThatThrownBy(() -> workflow.awaitAccountState(
                URI.create("http://127.0.0.1:8080/lobby"),
                URI.create("http://127.0.0.1:8081/accounts")))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(lobby, context);
    }

    @Test
    void signInCompletionRequiresLeavingTheSignInPath() {
        URI signIn = URI.create("http://127.0.0.1/sign-in");
        workflow.awaitSignInTransition(signIn);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Predicate<String>> predicate = ArgumentCaptor.forClass(Predicate.class);
        ArgumentCaptor<Page.WaitForURLOptions> options = ArgumentCaptor.forClass(Page.WaitForURLOptions.class);
        verify(lobby).waitForURL(predicate.capture(), options.capture());
        assertThat(options.getValue().timeout).isEqualTo(60_000);
        assertThat(predicate.getValue().test("http://127.0.0.1/sign-in?step=password")).isFalse();
        assertThat(predicate.getValue().test("http://127.0.0.1/lobby/accounts")).isTrue();
        assertThat(predicate.getValue().test("about:blank")).isFalse();
    }

    @Test
    void resetClosesOtherPagesButPreservesLobby() {
        Page game = mock(Page.class);
        Page closed = mock(Page.class);
        when(closed.isClosed()).thenReturn(true);
        when(context.pages()).thenReturn(List.of(lobby, game, closed));

        workflow.resetPages();

        verify(game).close();
        verify(lobby, never()).close();
        verify(closed, never()).close();
    }

    @Test
    void resetReportsClosedLobbyInsteadOfCreatingANewOne() {
        when(lobby.isClosed()).thenReturn(true);
        assertThatThrownBy(workflow::resetPages).isInstanceOf(BrowserWindowUnavailableException.class);
        verify(context, never()).pages();
    }

    @Test
    void closedSessionCannotAccessCookies() {
        session.close();
        assertThatThrownBy(() -> workflow.applyCookies(null, "127.0.0.1"))
                .isInstanceOf(IllegalStateException.class).hasMessage("Playwright session is closed");
        verify(context, never()).addCookies(any());
    }

    private void stubServerButton() {
        Locator rows = mock(Locator.class);
        Locator filtered = mock(Locator.class);
        Locator row = mock(Locator.class);
        when(lobby.locator("div[role='row']")).thenReturn(rows);
        when(rows.filter(any(Locator.FilterOptions.class))).thenReturn(filtered);
        when(filtered.first()).thenReturn(row);
        when(row.locator("button")).thenReturn(mock(Locator.class));
    }
}
