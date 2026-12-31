package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlaywrightGameSessionTest {
    @Test
    void waitsForAttackIndicatorBeforeReadingGameState() {
        PlaywrightSession session = mock(PlaywrightSession.class);
        PlaywrightGameSession gameSession = new PlaywrightGameSession(session, mock(WorkerLifecycle.class));
        Page game = mock(Page.class);
        Locator alert = mock(Locator.class);
        when(game.locator("#attack_alert")).thenReturn(alert);
        when(alert.first()).thenReturn(alert);
        when(alert.count()).thenReturn(1);
        when(alert.getAttribute("class")).thenReturn("attack_alert");
        ReflectionTestUtils.setField(gameSession, "game", game);
        ReflectionTestUtils.setField(gameSession, "actions", mock(BrowserActionSession.class));

        assertThat(gameSession.isAttacked()).isFalse();

        ArgumentCaptor<Locator.WaitForOptions> options = ArgumentCaptor.forClass(Locator.WaitForOptions.class);
        var order = inOrder(alert);
        order.verify(alert).waitFor(options.capture());
        order.verify(alert).count();
        order.verify(alert).getAttribute("class");
        assertThat(options.getValue().state).isEqualTo(WaitForSelectorState.ATTACHED);
    }
}
