package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlaywrightGalaxyOperationsTest {
    @Test
    void readsPlayersAndMoonsAndSpiesOnSelectedPlanet() {
        BrowserContext context = mock(BrowserContext.class);
        Page page = mock(Page.class);
        when(page.context()).thenReturn(context);
        Locator cells = mock(Locator.class);
        when(page.locator(".galaxyRow .cellPosition")).thenReturn(cells);
        when(cells.first()).thenReturn(mock(Locator.class));
        Locator galaxy = mock(Locator.class);
        Locator system = mock(Locator.class);
        when(page.locator("#galaxy_input")).thenReturn(galaxy);
        when(page.locator("#system_input")).thenReturn(system);
        when(galaxy.inputValue()).thenReturn("1");
        when(system.inputValue()).thenReturn("2");
        StringBuilder html = new StringBuilder();
        for (int position = 1; position <= 15; position++) {
            html.append("<div class='galaxyRow'><span class='cellPosition'>").append(position).append("</span>");
            if (position == 3) {
                html.append("<div class='cellPlayerName'><span class='playerName' rel='player123'>Player</span>")
                        .append("<pre>i</pre></div><div class='cellAlliance'>Alliance</div><div class='micromoon'></div>");
            }
            html.append("</div>");
        }
        when(page.content()).thenReturn(html.toString());
        Locator row = mock(Locator.class);
        Locator cell = mock(Locator.class);
        Locator playerName = mock(Locator.class);
        Locator button = mock(Locator.class);
        Locator hostile = mock(Locator.class);
        when(page.locator("#galaxyRow3")).thenReturn(row);
        when(row.count()).thenReturn(1);
        when(row.locator(".cellPosition")).thenReturn(cell);
        when(cell.innerText()).thenReturn("3");
        when(row.locator(".playerName")).thenReturn(playerName);
        when(playerName.getAttribute("rel")).thenReturn("player123");
        when(row.locator(".microplanet")).thenReturn(button);
        when(button.count()).thenReturn(1);
        when(button.locator(".fleetHostile")).thenReturn(hostile);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class), mock(Browser.class), context, page);
        BrowserActionSession actions = session.gameActions(page, "https://example.invalid");
        BrowserActionAttempt attempt = actions.beginCommand();
        TargetEntity existing = new TargetEntity(new Planet(1, 2, 4));
        List<TargetEntity> targets = new ArrayList<>(List.of(existing));

        actions.galaxy().updateGalaxy(new SystemView(1, 2), targets);

        assertThat(targets).hasSize(3).contains(existing);
        TargetEntity planet = targets.stream().filter(target -> target.position == 3 && target.type == ColonyType.PLANET)
                .findFirst().orElseThrow();
        TargetEntity moon = targets.stream().filter(target -> target.position == 3 && target.type == ColonyType.MOON)
                .findFirst().orElseThrow();
        assertThat(planet.player.code).isEqualTo("123");
        assertThat(planet.player.type).isEqualTo(TargetEntity.IN_ACTIVE);
        assertThat(moon.player).isSameAs(planet.player);
        doAnswer(invocation -> {
            assertThat(attempt.wasAttempted()).isTrue();
            return null;
        }).when(button).click();
        Planet coordinate = new Planet(1, 2, 3);
        Map<Planet, Boolean> spy = new HashMap<>(Map.of(coordinate, false));
        actions.galaxy().takeAction(spy, Mission.SPY);
        assertThat(spy.get(coordinate)).isTrue();
        verify(button).click();
        verify(hostile).waitFor(any());
        MessageService.getInstance().release(coordinate);
        actions.endCommand();
    }
}
