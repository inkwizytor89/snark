package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightEventFleetReaderTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page game = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
    private final Locator toggle = mock(Locator.class);
    private final Locator content = mock(Locator.class);
    private final Locator rows = mock(Locator.class);
    private final Locator first = mock(Locator.class);

    private PlaywrightEventFleetReader reader() {
        when(game.context()).thenReturn(context);
        Locator toggles = mock(Locator.class);
        when(game.locator(".event_list")).thenReturn(toggles);
        when(toggles.first()).thenReturn(toggle);
        when(game.locator("#eventHeader")).thenReturn(mock(Locator.class));
        when(game.locator("#eventContent")).thenReturn(content);
        when(content.locator("tr")).thenReturn(rows);
        when(rows.first()).thenReturn(first);
        return new PlaywrightEventFleetReader(session, game);
    }

    @Test
    void opensWaitsReadsAndClosesTable() {
        PlaywrightEventFleetReader reader = reader();
        when(rows.count()).thenReturn(1);
        when(rows.nth(0)).thenReturn(first);
        Locator countdownMatches = mock(Locator.class);
        Locator countdown = mock(Locator.class);
        Locator hostiles = mock(Locator.class);
        when(first.locator(".countDown")).thenReturn(countdownMatches);
        when(countdownMatches.first()).thenReturn(countdown);
        when(countdown.locator(".hostile")).thenReturn(hostiles);
        when(countdown.innerText()).thenReturn("");

        assertThat(reader.readEventFleet()).isEmpty();
        var order = inOrder(toggle, content, first, rows);
        order.verify(toggle).waitFor(any());
        order.verify(toggle).click();
        order.verify(content).waitFor(any());
        order.verify(first).waitFor(any());
        order.verify(rows).count();
        order.verify(toggle).click();
    }

    @Test
    void changingRowCountFailsInsteadOfReturningPartialEvents() {
        PlaywrightEventFleetReader reader = reader();
        when(rows.count()).thenReturn(1, 2);
        when(rows.nth(0)).thenReturn(first);
        Locator countdownMatches = mock(Locator.class);
        Locator countdown = mock(Locator.class);
        when(first.locator(".countDown")).thenReturn(countdownMatches);
        when(countdownMatches.first()).thenReturn(countdown);
        when(countdown.locator(".hostile")).thenReturn(mock(Locator.class));
        when(countdown.innerText()).thenReturn("");

        assertThatThrownBy(reader::readEventFleet)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("changed");
        verify(toggle, times(2)).click();
    }

    @Test
    void closesTableAndPreservesBothReadAndCloseFailures() {
        PlaywrightEventFleetReader reader = reader();
        RuntimeException failure = new IllegalStateException("read failed");
        RuntimeException closeFailure = new IllegalStateException("close failed");
        doThrow(failure).when(content).waitFor(any());
        doNothing().doThrow(closeFailure).when(toggle).click();

        assertThatThrownBy(reader::readEventFleet).isSameAs(failure)
                .satisfies(error -> assertThat(error.getSuppressed()).containsExactly(closeFailure));
    }

    @Test
    void missingToggleIsFailureRatherThanEmptyFleetList() {
        PlaywrightEventFleetReader reader = reader();
        doThrow(new IllegalStateException("missing event list")).when(toggle).waitFor(any());
        assertThatThrownBy(reader::readEventFleet).hasMessage("missing event list");
        verify(toggle, never()).click();
    }
}
