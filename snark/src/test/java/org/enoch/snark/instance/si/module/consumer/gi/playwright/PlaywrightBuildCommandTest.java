package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.action.command.BuildCommand;
import org.enoch.snark.action.processor.*;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.building.BuildRequest;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightBuildCommandTest {
    private final ColonyEntity previousColony = Core.getLastVisited();

    @AfterEach
    void restoreColony() {
        Core.setLastVisited(previousColony);
    }

    @Test
    void dispatchesBuildAndRetainsAttemptWhenRefreshPersistenceFails() {
        BrowserContext context = mock(BrowserContext.class);
        Page game = mock(Page.class);
        when(game.context()).thenReturn(context);
        PlaywrightSession session = new PlaywrightSession(
                mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
        Locator html = mock(Locator.class);
        Locator matches = mock(Locator.class);
        Locator node = mock(Locator.class);
        when(game.locator("html")).thenReturn(html);
        when(html.locator(anyString())).thenReturn(matches);
        when(matches.first()).thenReturn(node);
        when(matches.count()).thenReturn(0);
        when(node.locator(anyString())).thenReturn(matches);
        when(node.getAttribute(anyString())).thenReturn("42");
        when(node.innerText()).thenReturn("1");
        Locator technologies = mock(Locator.class);
        Locator buildings = mock(Locator.class);
        Locator building = mock(Locator.class);
        Locator levels = mock(Locator.class);
        Locator level = mock(Locator.class);
        Locator upgrades = mock(Locator.class);
        Locator upgrade = mock(Locator.class);
        when(game.locator("#technologies")).thenReturn(technologies);
        when(technologies.locator(".metalMine")).thenReturn(buildings);
        when(buildings.first()).thenReturn(building);
        when(building.locator(".level")).thenReturn(levels);
        when(levels.count()).thenReturn(1);
        when(levels.first()).thenReturn(level);
        when(level.innerText()).thenReturn("1");
        when(building.locator(".upgrade")).thenReturn(upgrades);
        when(upgrades.count()).thenReturn(1);
        when(upgrades.first()).thenReturn(upgrade);
        ColonyRepository repository = mock(ColonyRepository.class);
        when(repository.save(any(ColonyEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0))
                .thenThrow(new IllegalStateException("refresh failed"));
        CommandProcessor dispatcher = new CommandProcessor(new BuildProcessor(repository, mock(PlayerRepository.class)),
                mock(OpenPageProcessor.class), mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class),
                mock(EmpireProcessor.class),
                mock(ReadMessageProcessor.class), mock(RecallProcessor.class), mock(SendMessageToPlayerProcessor.class),
                mock(UpdateFleetEventsProcessor.class), mock(UpdateResearchProcessor.class), mock(FleetSendProcessor.class),
                mock(UpdateAnomalyStatusProcessor.class), mock(PrepareAnomalyProcessor.class));
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 11;
        BuildRequirements requirements = mock(BuildRequirements.class);
        requirements.request = new BuildRequest(Building.metalMine, 2);
        BrowserActionSession actions = session.gameActions(game, "http://127.0.0.1/game");
        try (var services = mockStatic(TechnologyService.class)) {
            TechnologyService service = mock(TechnologyService.class);
            services.when(TechnologyService::getInstance).thenReturn(service);
            BuildCommand command = new BuildCommand(colony, requirements);

            assertThatThrownBy(() -> dispatcher.execute(actions, command))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside a command");
            verify(game, never()).navigate(anyString());

            BrowserActionAttempt attempt = actions.beginCommand();
            assertThatThrownBy(() -> dispatcher.execute(actions, command))
                    .isInstanceOf(IllegalStateException.class).hasMessage("refresh failed");
            assertThat(attempt.wasAttempted()).isTrue();
            assertThat(attempt.action()).isEqualTo("technology upgrade");
            verify(upgrade).click();
            actions.endCommand();
        }
    }
}
