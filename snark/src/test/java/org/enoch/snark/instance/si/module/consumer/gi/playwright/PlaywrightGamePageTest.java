package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.common.type.UrlComponent;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PlaywrightGamePageTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page game = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
    private final ColonyEntity previousColony = Core.getLastVisited();
    private final int fleetCount = Navigator.getFleetCount();
    private final int fleetMax = Navigator.getFleetFreeSlots() + fleetCount;
    private final int expeditionCount = Navigator.getExpeditionCount();
    private final int expeditionMax = Navigator.getExpeditionMax();

    @AfterEach
    void restoreState() {
        Core.setLastVisited(previousColony);
        Navigator.setFleetCount(fleetCount);
        Navigator.setFleetMax(fleetMax);
        Navigator.setExpeditionCount(expeditionCount);
        Navigator.setExpeditionMax(expeditionMax);
    }

    @Test
    void navigatesToSuppliesAndRefreshesResourcesProducersAndQueues() {
        when(game.context()).thenReturn(context);
        Locator html = mock(Locator.class);
        Locator matches = mock(Locator.class);
        Locator node = mock(Locator.class);
        when(game.locator("html")).thenReturn(html);
        when(html.locator(anyString())).thenReturn(matches);
        when(matches.first()).thenReturn(node);
        when(matches.count()).thenReturn(0);
        when(node.locator(anyString())).thenReturn(matches);
        when(node.getAttribute(anyString())).thenReturn("42");
        when(node.innerText()).thenReturn("5");
        GIUrl url = session.gameUrl(game, "http://127.0.0.1/game");
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 11;

        assertThat(url.openComponent(UrlComponent.SUPPLIES, colony)).isSameAs(colony);

        verify(game).navigate("http://127.0.0.1/game?page=ingame&component=supplies&cp=11");
        assertThat(colony.metal).isEqualTo(42L);
        assertThat(colony.crystal).isEqualTo(42L);
        assertThat(colony.metalMine).isEqualTo(5L);
        assertThat(colony.solarSatellite).isEqualTo(5L);
        assertThat(colony.updated).isNotNull();
        assertThat(Core.getLastVisited()).isSameAs(colony);
        verify(html).locator("#productionboxbuildingcomponent");
        verify(html).locator("#productionboxshipyardcomponent");
    }

    @Test
    void readsFleetSlotsThroughTheGamePage() {
        when(game.context()).thenReturn(context);
        Locator slots = mock(Locator.class);
        when(game.locator("#slots")).thenReturn(slots);
        when(slots.innerText()).thenReturn("Fleet 2 / 10 Expedition 1 / 4");

        session.gameUrl(game, "http://127.0.0.1/game").loadFleetStatus();

        assertThat(Navigator.getFleetCount()).isEqualTo(2);
        assertThat(Navigator.getFleetFreeSlots()).isEqualTo(8);
        assertThat(Navigator.getExpeditionCount()).isEqualTo(1);
        assertThat(Navigator.getExpeditionMax()).isEqualTo(4);
    }

    @Test
    void rejectsClosedSessionAndForeignOrClosedGamePages() {
        when(game.context()).thenReturn(mock(BrowserContext.class), context, context);
        assertThatThrownBy(() -> session.gameUrl(game, "http://127.0.0.1/game"))
                .isInstanceOf(IllegalArgumentException.class);
        when(game.isClosed()).thenReturn(true, false);
        assertThatThrownBy(() -> session.gameUrl(game, "http://127.0.0.1/game"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
        GIUrl url = session.gameUrl(game, "http://127.0.0.1/game");
        session.close();
        assertThatThrownBy(url::openMessages)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
        verify(game, never()).navigate(anyString());
    }
}
