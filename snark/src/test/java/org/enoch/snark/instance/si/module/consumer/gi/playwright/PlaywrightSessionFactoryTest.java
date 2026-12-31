package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightSessionFactoryTest {
    private final Playwright playwright = mock(Playwright.class);
    private final BrowserType chromium = mock(BrowserType.class);
    private final Browser browser = mock(Browser.class);
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page page = mock(Page.class);
    private final PlaywrightSessionFactory factory = new PlaywrightSessionFactory();

    @Test
    void createsIsolatedSessionWithConfiguredModeAndClosesInOrder() {
        for (boolean headless : new boolean[]{false, true}) {
            reset(playwright, chromium, browser, context, page);
            prepareMocks();
            try (var creation = mockStatic(Playwright.class)) {
                creation.when(() -> Playwright.create(any())).thenReturn(playwright);
                PlaywrightSession session = factory.create(headless);

                ArgumentCaptor<Playwright.CreateOptions> createOptions =
                        ArgumentCaptor.forClass(Playwright.CreateOptions.class);
                creation.verify(() -> Playwright.create(createOptions.capture()));
                assertThat(createOptions.getValue().env)
                        .containsEntry("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
                ArgumentCaptor<BrowserType.LaunchOptions> launchOptions =
                        ArgumentCaptor.forClass(BrowserType.LaunchOptions.class);
                verify(chromium).launch(launchOptions.capture());
                assertThat(launchOptions.getValue().headless).isEqualTo(headless);
                if (headless) {
                    assertThat(launchOptions.getValue().args).isNull();
                } else {
                    assertThat(launchOptions.getValue().args).containsExactly("--start-maximized");
                }
                ArgumentCaptor<Browser.NewContextOptions> contextOptions =
                        ArgumentCaptor.forClass(Browser.NewContextOptions.class);
                verify(browser).newContext(contextOptions.capture());
                if (headless) {
                    assertThat(contextOptions.getValue().viewportSize).isNull();
                } else {
                    assertThat(contextOptions.getValue().viewportSize).isEmpty();
                }
                assertThat(session.page()).isSameAs(page);
                session.close();
                session.close();
                var order = inOrder(context, browser, playwright);
                order.verify(context).close();
                order.verify(browser).close();
                order.verify(playwright).close();
                verify(context, times(1)).close();
                verify(browser, times(1)).close();
                verify(playwright, times(1)).close();
                assertThatThrownBy(session::page).isInstanceOf(IllegalStateException.class);
            }
        }
    }

    @Test
    void startupFailureClosesAllCreatedResourcesAndPreservesFailures() {
        prepareMocks();
        RuntimeException failure = new IllegalStateException("page failed");
        RuntimeException cleanup = new IllegalStateException("context close failed");
        when(context.newPage()).thenThrow(failure);
        doThrow(cleanup).when(context).close();
        try (var creation = mockStatic(Playwright.class)) {
            creation.when(() -> Playwright.create(any())).thenReturn(playwright);

            assertThatThrownBy(() -> factory.create(false)).isSameAs(failure)
                    .satisfies(error -> assertThat(error.getSuppressed()).containsExactly(cleanup));
            var order = inOrder(context, browser, playwright);
            order.verify(context).close();
            order.verify(browser).close();
            order.verify(playwright).close();
        }
    }

    @Test
    void launchFailureClosesPlaywrightWithoutClosingUncreatedResources() {
        when(playwright.chromium()).thenReturn(chromium);
        when(chromium.launch(any())).thenThrow(new IllegalStateException("browser unavailable"));
        try (var creation = mockStatic(Playwright.class)) {
            creation.when(() -> Playwright.create(any())).thenReturn(playwright);
            assertThatThrownBy(() -> factory.create(false))
                    .isInstanceOf(IllegalStateException.class).hasMessage("browser unavailable");
            verify(playwright).close();
            verifyNoInteractions(browser, context, page);
        }
    }

    @Test
    void contextCreationFailureClosesBrowserAndPlaywright() {
        when(playwright.chromium()).thenReturn(chromium);
        when(chromium.launch(any())).thenReturn(browser);
        when(browser.newContext(any(Browser.NewContextOptions.class)))
                .thenThrow(new IllegalStateException("context unavailable"));
        try (var creation = mockStatic(Playwright.class)) {
            creation.when(() -> Playwright.create(any())).thenReturn(playwright);
            assertThatThrownBy(() -> factory.create(false))
                    .isInstanceOf(IllegalStateException.class).hasMessage("context unavailable");
            var order = inOrder(browser, playwright);
            order.verify(browser).close();
            order.verify(playwright).close();
            verifyNoInteractions(context, page);
        }
    }

    @Test
    void sessionsUseSeparateBrowserContexts() {
        Playwright otherPlaywright = mock(Playwright.class);
        BrowserType otherChromium = mock(BrowserType.class);
        Browser otherBrowser = mock(Browser.class);
        BrowserContext otherContext = mock(BrowserContext.class);
        Page otherPage = mock(Page.class);
        prepareMocks();
        when(otherPlaywright.chromium()).thenReturn(otherChromium);
        when(otherChromium.launch(any())).thenReturn(otherBrowser);
        when(otherBrowser.newContext(any(Browser.NewContextOptions.class))).thenReturn(otherContext);
        when(otherContext.newPage()).thenReturn(otherPage);
        try (var creation = mockStatic(Playwright.class)) {
            creation.when(() -> Playwright.create(any())).thenReturn(playwright, otherPlaywright);
            PlaywrightSession first = factory.create(false);
            PlaywrightSession second = factory.create(false);
            assertThat(first.page()).isSameAs(page).isNotSameAs(second.page());
            first.close();
            verify(context).close();
            verify(otherContext, never()).close();
            assertThat(second.page()).isSameAs(otherPage);
            second.close();
            verify(otherContext).close();
        }
    }

    @Test
    void closeAttemptsAllResourcesAndPreservesCleanupErrors() {
        prepareMocks();
        RuntimeException first = new IllegalStateException("context");
        RuntimeException second = new IllegalStateException("browser");
        doThrow(first).when(context).close();
        doThrow(second).when(browser).close();
        try (var creation = mockStatic(Playwright.class)) {
            creation.when(() -> Playwright.create(any())).thenReturn(playwright);
            PlaywrightSession session = factory.create(false);
            assertThatThrownBy(session::close).isSameAs(first)
                    .satisfies(error -> assertThat(error.getSuppressed()).containsExactly(second));
            verify(playwright).close();
            session.close();
            verify(context, times(1)).close();
        }
    }

    @Test
    void accessAndCloseFromAnotherThreadAreRejectedWithoutClosingResources() throws Exception {
        prepareMocks();
        try (var creation = mockStatic(Playwright.class)) {
            creation.when(() -> Playwright.create(any())).thenReturn(playwright);
            PlaywrightSession session = factory.create(false);
            var executor = Executors.newSingleThreadExecutor();
            try {
                var result = executor.submit(() -> {
                    assertThatThrownBy(session::page).isInstanceOf(IllegalStateException.class);
                    assertThatThrownBy(session::close).isInstanceOf(IllegalStateException.class);
                });
                result.get(5, TimeUnit.SECONDS);
                verify(context, never()).close();
                session.close();
                verify(context).close();
            } finally {
                executor.shutdownNow();
            }
        }
    }

    private void prepareMocks() {
        when(playwright.chromium()).thenReturn(chromium);
        when(chromium.launch(any())).thenReturn(browser);
        when(browser.newContext(any(Browser.NewContextOptions.class))).thenReturn(context);
        when(context.newPage()).thenReturn(page);
    }
}
