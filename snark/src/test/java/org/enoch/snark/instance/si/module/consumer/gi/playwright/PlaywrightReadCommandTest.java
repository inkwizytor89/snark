package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.common.type.UrlComponent;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.EmpireLoadCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.UpdateHighScoreCommand;
import org.enoch.snark.action.command.UpdateResearchCommand;
import org.enoch.snark.action.command.UpdateFleetEventsCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.action.processor.*;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserReadSession;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PlaywrightReadCommandTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page game = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
    private final ColonyRepository colonies = mock(ColonyRepository.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final ColonyEntity previousColony = Core.getLastVisited();

    @AfterEach
    void restoreColony() {
        Core.setLastVisited(previousColony);
    }

    private CommandProcessor processor() {
        return new CommandProcessor(mock(BuildProcessor.class), new OpenPageProcessor(colonies),
                mock(GalaxyAnalyzeProcessor.class),
                new LoadColoniesProcessor(mock(Core.class), colonies, mock(FleetRepository.class),
                        mock(ExpressionService.class)),
                mock(EmpireProcessor.class),
                mock(ReadMessageProcessor.class), mock(RecallProcessor.class),
                mock(SendMessageToPlayerProcessor.class), mock(UpdateFleetEventsProcessor.class),
                new UpdateResearchProcessor(players), mock(FleetSendProcessor.class), mock(UpdateAnomalyStatusProcessor.class),
                mock(PrepareAnomalyProcessor.class));
    }

    @Test
    void routesColonyLoadFromPlaywrightPageIntoProcessor() {
        when(game.context()).thenReturn(context);
        Locator locator = mock(Locator.class);
        when(game.locator(anyString())).thenReturn(locator);
        when(game.content()).thenReturn("""
                <div id="countColonies">1 / 12</div>
                <div id="planetList"><div id="planet-11">
                <span class="planet-koords">[1:2:3]</span></div></div>
                """);
        when(colonies.findAll()).thenReturn(List.of());
        Core.setLastVisited(new ColonyEntity());
        BrowserReadSession reader = session.gameReader(game, "http://127.0.0.1/game");
        LoadColoniesCommand command = new LoadColoniesCommand();

        assertThat(processor().execute(reader, command)).isEqualTo(ExecutionIssue.NO_ISSUE);

        assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.IN_PROGRESS);
        verify(colonies).save(argThat(colony -> colony.cp == 11 && colony.galaxy == 1));
    }

    @Test
    void routesOpenPageAndResearchThroughPlaywrightNavigation() {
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
        PlayerEntity player = new PlayerEntity();
        when(players.mainPlayer()).thenReturn(player);
        ColonyEntity colony = new ColonyEntity();
        colony.cp = 11;
        BrowserReadSession reader = session.gameReader(game, "http://127.0.0.1/game");
        CommandProcessor processor = processor();

        assertThat(processor.execute(reader, new OpenPageCommand(UrlComponent.OVERVIEW, colony)))
                .isEqualTo(ExecutionIssue.NO_ISSUE);
        assertThat(processor.execute(reader, new UpdateResearchCommand())).isEqualTo(ExecutionIssue.NO_ISSUE);

        verify(game).navigate("http://127.0.0.1/game?page=ingame&component=overview&cp=11");
        verify(game).navigate("http://127.0.0.1/game?page=ingame&component=research");
        verify(colonies).save(colony);
        assertThat(colony.metal).isEqualTo(42L);
        assertThat(player.energyTechnology).isEqualTo(5L);
        assertThat(player.updated).isNotNull();
    }

    @Test
    void refusesUnsupportedCommandsWithoutTouchingPage() {
        when(game.context()).thenReturn(context);
        BrowserReadSession reader = session.gameReader(game, "http://127.0.0.1/game");

        assertThatThrownBy(() -> processor().execute(reader, new UpdateHighScoreCommand(1)))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("UpdateHighScoreCommand");
        verify(game, never()).navigate(anyString());
    }

    @Test
    void dispatchesFleetRefreshToProcessorUsingPlaywrightSession() {
        when(game.context()).thenReturn(context);
        UpdateFleetEventsProcessor eventsProcessor = mock(UpdateFleetEventsProcessor.class);
        when(eventsProcessor.execute(any(), any(), any())).thenReturn(ExecutionIssue.NO_ISSUE);
        CommandProcessor dispatcher = new CommandProcessor(mock(BuildProcessor.class), mock(OpenPageProcessor.class),
                mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class), mock(EmpireProcessor.class),
                mock(ReadMessageProcessor.class),
                mock(RecallProcessor.class), mock(SendMessageToPlayerProcessor.class), eventsProcessor,
                mock(UpdateResearchProcessor.class), mock(FleetSendProcessor.class), mock(UpdateAnomalyStatusProcessor.class),
                mock(PrepareAnomalyProcessor.class));
        BrowserReadSession reader = session.gameReader(game, "http://127.0.0.1/game");
        UpdateFleetEventsCommand command = new UpdateFleetEventsCommand();

        assertThat(dispatcher.execute(reader, command)).isEqualTo(ExecutionIssue.NO_ISSUE);
        verify(eventsProcessor).execute(same(reader.url()), same(reader.eventFleets()), same(command));
    }

    @Test
    void dispatchesEmpireLoadToProcessorUsingBrowserReadSession() {
        EmpireProcessor empireProcessor = mock(EmpireProcessor.class);
        EmpireReader empireReader = mock(EmpireReader.class);
        BrowserReadSession reader = mock(BrowserReadSession.class);
        EmpireLoadCommand command = new EmpireLoadCommand();
        when(reader.empire()).thenReturn(empireReader);
        when(empireProcessor.execute(empireReader, command)).thenReturn(ExecutionIssue.NO_ISSUE);
        CommandProcessor dispatcher = new CommandProcessor(mock(BuildProcessor.class), mock(OpenPageProcessor.class),
                mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class), empireProcessor,
                mock(ReadMessageProcessor.class), mock(RecallProcessor.class),
                mock(SendMessageToPlayerProcessor.class), mock(UpdateFleetEventsProcessor.class),
                mock(UpdateResearchProcessor.class), mock(FleetSendProcessor.class), mock(UpdateAnomalyStatusProcessor.class),
                mock(PrepareAnomalyProcessor.class));

        assertThat(dispatcher.execute(reader, command)).isEqualTo(ExecutionIssue.NO_ISSUE);

        verify(empireProcessor).execute(empireReader, command);
    }
}
