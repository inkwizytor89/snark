package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.Cookie;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserWindowUnavailableException;
import org.enoch.snark.instance.si.module.consumer.Credentials;

import java.net.URI;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.GF_COOKIE_CONSENT;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.GF_COOKIE_DOMAIN;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.GF_COOKIE_CONSENT_YES;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.GF_TOKEN_PRODUCTION;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.LOGIN_BUTTON;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.LOGIN_INPUT;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.PASSWORD_BUTTON;
import static org.enoch.snark.instance.si.module.consumer.gi.LobbyConstants.PASSWORD_INPUT;

final class PlaywrightLobby {
    private static final double TIMEOUT_MILLIS = 60_000;
    private final PlaywrightSession session;

    enum AccountState {
        ACCOUNTS,
        SIGN_IN,
        OTHER_LOBBY_PAGE
    }

    PlaywrightLobby(PlaywrightSession session) {
        this.session = Objects.requireNonNull(session, "session");
    }

    void applyCookies(String token, String cookieDomain) {
        if (cookieDomain == null || cookieDomain.isBlank()) {
            throw new IllegalArgumentException("Cookie domain must not be blank");
        }
        List<Cookie> cookies = new ArrayList<>();
        if (token != null) {
            cookies.add(new Cookie(GF_TOKEN_PRODUCTION, token).setDomain(cookieDomain).setPath("/"));
        }
        cookies.add(new Cookie(GF_COOKIE_CONSENT, GF_COOKIE_CONSENT_YES)
                .setDomain(GF_COOKIE_DOMAIN).setPath("/")
                .setExpires(ZonedDateTime.now(ZoneOffset.UTC).plusYears(100).toEpochSecond()));
        session.context().addCookies(cookies);
    }

    String readToken(String lobbyUrl) {
        Objects.requireNonNull(lobbyUrl, "lobbyUrl");
        return session.context().cookies(lobbyUrl).stream()
                .filter(cookie -> GF_TOKEN_PRODUCTION.equals(cookie.name))
                .map(cookie -> cookie.value)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Lobby token cookie is missing"));
    }

    void submitCredentials(URI signInUrl, Credentials credentials) {
        requireHttpOrigin(signInUrl);
        Objects.requireNonNull(credentials, "credentials");
        Page page = session.page();
        page.navigate(signInUrl.toString());
        page.locator("#" + LOGIN_INPUT).fill(credentials.login());
        page.locator("#" + LOGIN_BUTTON).click();
        page.locator("#" + PASSWORD_INPUT).fill(credentials.password());
        page.locator("#" + PASSWORD_BUTTON).click();
    }

    void awaitSignInTransition(URI signInUrl) {
        requireHttpOrigin(signInUrl);
        session.page().waitForURL(url -> {
            try {
                URI current = URI.create(url);
                return current.getHost() != null
                        && ("http".equalsIgnoreCase(current.getScheme()) || "https".equalsIgnoreCase(current.getScheme()))
                        && (!sameOrigin(current, signInUrl) || !samePath(current, signInUrl));
            } catch (IllegalArgumentException exception) {
                return false;
            }
        }, new Page.WaitForURLOptions().setTimeout(TIMEOUT_MILLIS));
    }

    AccountState awaitAccountState(URI lobbyUrl, URI accountsUrl) {
        requireHttpOrigin(lobbyUrl);
        requireHttpOrigin(accountsUrl);
        if (!sameOrigin(lobbyUrl, accountsUrl)) {
            throw new IllegalArgumentException("Account URL must belong to the lobby origin");
        }
        Page page = session.page();
        AccountState[] result = new AccountState[1];
        session.context().waitForCondition(() -> {
            if (page.isClosed()) {
                throw new BrowserWindowUnavailableException("The lobby browser window was closed");
            }
            String currentUrl = page.url();
            if (isLobbyUrl(currentUrl, lobbyUrl)) {
                URI current = URI.create(currentUrl);
                if (samePath(current, accountsUrl)) {
                    if (page.locator("#myAccounts").count() > 0) {
                        result[0] = AccountState.ACCOUNTS;
                        return true;
                    }
                } else {
                    result[0] = AccountState.OTHER_LOBBY_PAGE;
                    return true;
                }
            }
            if (page.locator("#" + LOGIN_INPUT).isVisible()) {
                result[0] = AccountState.SIGN_IN;
                return true;
            }
            return false;
        }, new BrowserContext.WaitForConditionOptions().setTimeout(TIMEOUT_MILLIS));
        return result[0];
    }

    void resetPages() {
        Page lobby = session.page();
        if (lobby.isClosed()) {
            throw new BrowserWindowUnavailableException("The lobby browser window was closed");
        }
        for (Page page : List.copyOf(session.context().pages())) {
            if (page != lobby && !page.isClosed()) {
                page.close();
            }
        }
    }

    Page openServer(String serverName, URI expectedServer) {
        if (serverName == null || serverName.isBlank()) {
            throw new IllegalArgumentException("Server name must not be blank");
        }
        requireHttpOrigin(expectedServer);
        Page lobby = session.page();
        Locator row = lobby.locator("div[role='row']")
                .filter(new Locator.FilterOptions().setHasText(serverName)).first();
        Locator button = row.locator("button");
        try {
            lobby.waitForPopup(new Page.WaitForPopupOptions().setTimeout(TIMEOUT_MILLIS), button::click);
        } catch (TimeoutError exception) {
            throw new IllegalStateException("The game server browser tab did not open", exception);
        }
        AtomicReference<Page> gamePage = new AtomicReference<>();
        try {
            session.context().waitForCondition(() -> {
                for (Page page : session.context().pages()) {
                    if (!page.isClosed() && isExpectedOrigin(page.url(), expectedServer)) {
                        gamePage.set(page);
                        return true;
                    }
                }
                return false;
            }, new BrowserContext.WaitForConditionOptions().setTimeout(TIMEOUT_MILLIS));
        } catch (TimeoutError exception) {
            if (lobby.isClosed()) {
                throw new BrowserWindowUnavailableException("The lobby browser window was closed", exception);
            }
            throw new IllegalStateException("The game server tab did not reach the expected server", exception);
        }
        Page result = gamePage.get();
        if (result == null || result.isClosed()) {
            throw new BrowserWindowUnavailableException("The game server browser window was closed");
        }
        return result;
    }

    private static void requireHttpOrigin(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException("Game server must be an absolute HTTP or HTTPS URL");
        }
    }

    private static boolean isExpectedOrigin(String value, URI expected) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            URI actual = URI.create(value);
            return sameOrigin(actual, expected);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean sameOrigin(URI actual, URI expected) {
        return actual.getHost() != null && actual.getScheme() != null && actual.getUserInfo() == null
                && actual.getScheme().equalsIgnoreCase(expected.getScheme())
                && actual.getHost().equalsIgnoreCase(expected.getHost())
                && effectivePort(actual) == effectivePort(expected);
    }

    private static boolean samePath(URI actual, URI expected) {
        return Objects.equals(actual.getPath(), expected.getPath())
                || Objects.equals(actual.getPath(), expected.getPath() + "/");
    }

    private static boolean isLobbyUrl(String value, URI lobby) {
        if (!isExpectedOrigin(value, lobby)) {
            return false;
        }
        String path = URI.create(value).getPath();
        String root = lobby.getPath();
        if (root == null || root.isEmpty() || "/".equals(root)) {
            return true;
        }
        String prefix = root.endsWith("/") ? root : root + "/";
        return path != null && (path.equals(root) || path.startsWith(prefix));
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }
}
