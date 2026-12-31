package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.si.module.consumer.gi.GameStateReader;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PlaywrightGameStateTest {
    @Test
    void readsResourcesFromGamePageAndRejectsUseAfterClose() {
        BrowserContext context = mock(BrowserContext.class);
        Page game = mock(Page.class);
        Locator html = mock(Locator.class);
        Locator resourcesMatches = mock(Locator.class);
        Locator resources = mock(Locator.class);
        when(game.context()).thenReturn(context);
        when(game.locator("html")).thenReturn(html);
        when(html.locator("#resources")).thenReturn(resourcesMatches);
        when(resourcesMatches.first()).thenReturn(resources);
        for (String name : new String[]{"metal", "crystal", "deuterium", "energy"}) {
            Locator matches = mock(Locator.class);
            Locator resource = mock(Locator.class);
            when(resources.locator("#resources_" + name)).thenReturn(matches);
            when(matches.first()).thenReturn(resource);
            when(resource.getAttribute("data-raw")).thenReturn("42");
        }
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class),
                mock(Browser.class), context, mock(Page.class));
        GameStateReader reader = session.gameState(game);
        ColonyEntity colony = new ColonyEntity();

        reader.updateResources(colony);
        assertThat(colony.metal).isEqualTo(42L);
        assertThat(colony.energy).isEqualTo(42L);
        session.close();
        assertThatThrownBy(() -> reader.updateResources(colony))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
    }
}
