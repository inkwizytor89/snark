package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.BuildCommand;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.UpdateResearchCommand;
import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.MessageEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.MessageRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.technology.LFBuilding;
import org.enoch.snark.instance.model.technology.Research;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.building.BuildRequest;
import org.enoch.snark.instance.si.module.building.BuildRequirements;
import org.enoch.snark.instance.si.module.consumer.gi.BaseGameInfoGIR;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyGIR;
import org.enoch.snark.instance.si.module.consumer.gi.TechnologyActions;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.common.type.UrlComponent.OVERVIEW;
import static org.enoch.common.type.UrlComponent.SUPPLIES;
import static org.enoch.common.type.UrlComponent.LFBUILDINGS;
import static org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
import static org.enoch.snark.action.command.status.ExecutionIssue.OTHER;
import static org.mockito.Mockito.*;

class ProcessorSessionIsolationTest {

    @Test
    void buildUsesEachExecutionSessionForUpgradeAndRefresh() {
        ColonyRepository colonies = mock(ColonyRepository.class);
        PlayerRepository players = mock(PlayerRepository.class);
        BuildProcessor processor = new BuildProcessor(colonies, players);
        Wd first = mock(Wd.class);
        Wd second = mock(Wd.class);
        GIUrl firstUrl = mock(GIUrl.class);
        GIUrl secondUrl = mock(GIUrl.class);
        when(first.url()).thenReturn(firstUrl);
        when(second.url()).thenReturn(secondUrl);
        ColonyEntity colony = colony(12);
        when(firstUrl.openComponent(SUPPLIES, colony)).thenReturn(colony);
        when(secondUrl.openComponent(SUPPLIES, colony)).thenReturn(colony);
        BuildRequirements requirements = mock(BuildRequirements.class);
        requirements.request = new BuildRequest(Building.metalMine, 1);
        TechnologyService service = mock(TechnologyService.class);
        List<List<?>> arguments = new ArrayList<>();

        try (var services = mockStatic(TechnologyService.class, CALLS_REAL_METHODS);
             var readers = mockConstruction(TechnologyGIR.class, (reader, context) -> {
                 arguments.add(context.arguments());
                 when(reader.upgradeBuilding(requirements)).thenReturn(true);
                 when(reader.updateQueue(colony, TechnologyService.BUILDING)).thenReturn(15L);
             })) {
            services.when(TechnologyService::getInstance).thenReturn(service);
            BuildCommand firstCommand = new BuildCommand(colony, requirements);
            BuildCommand secondCommand = new BuildCommand(colony, requirements);

            assertThat(processor.execute(first, firstCommand)).isEqualTo(NO_ISSUE);
            assertThat(processor.execute(second, secondCommand)).isEqualTo(NO_ISSUE);
            assertThat(readers.constructed()).hasSize(2);
            assertThat(arguments).containsExactly(List.of(first), List.of(second));
            verify(firstUrl, times(2)).openComponent(SUPPLIES, colony);
            verify(secondUrl, times(2)).openComponent(SUPPLIES, colony);
            verify(readers.constructed().get(0)).updateQueue(colony, TechnologyService.BUILDING);
            verify(readers.constructed().get(1)).updateQueue(colony, TechnologyService.BUILDING);
            assertThat(firstCommand.getFollowingAction().getCommand()).isInstanceOf(OpenPageCommand.class);
            assertThat(secondCommand.getFollowingAction().getCommand()).isInstanceOf(OpenPageCommand.class);
            assertThat(firstCommand.getFollowingAction().getSecondsToDelay()).isEqualTo(15);
            assertThat(secondCommand.getFollowingAction().getSecondsToDelay()).isEqualTo(15);
        }
    }

    @Test
    void researchAndLifeformBuildsRefreshTheirOwnQueues() {
        ColonyRepository colonies = mock(ColonyRepository.class);
        PlayerRepository players = mock(PlayerRepository.class);
        BuildProcessor processor = new BuildProcessor(colonies, players);
        GIUrl url = mock(GIUrl.class);
        TechnologyActions actions = mock(TechnologyActions.class);
        ColonyEntity colony = colony(12);
        PlayerEntity player = new PlayerEntity();
        when(players.mainPlayer()).thenReturn(player);
        when(url.openComponent(LFBUILDINGS, colony)).thenReturn(colony);
        BuildRequirements research = mock(BuildRequirements.class);
        research.request = new BuildRequest(Research.energyTechnology, 1);
        BuildRequirements lifeform = mock(BuildRequirements.class);
        lifeform.request = new BuildRequest(LFBuilding.lifeformTech11101, 1);
        when(actions.upgradeBuilding(any())).thenReturn(true);
        when(actions.updateQueue(null, TechnologyService.RESEARCH)).thenReturn(10L);
        when(actions.updateQueue(colony, TechnologyService.LIFE_FORM_BUILDINGS)).thenReturn(20L);
        TechnologyService service = mock(TechnologyService.class);

        try (var services = mockStatic(TechnologyService.class, CALLS_REAL_METHODS)) {
            services.when(TechnologyService::getInstance).thenReturn(service);
            BuildCommand researchCommand = new BuildCommand(colony, research);
            BuildCommand lifeformCommand = new BuildCommand(colony, lifeform);

            assertThat(processor.execute(url, actions, researchCommand)).isEqualTo(NO_ISSUE);
            assertThat(processor.execute(url, actions, lifeformCommand)).isEqualTo(NO_ISSUE);
            verify(url, times(2)).openResearch(player);
            verify(url, never()).openComponent(org.enoch.common.type.UrlComponent.RESEARCH, colony);
            verify(actions).updateQueue(null, TechnologyService.RESEARCH);
            verify(actions).updateQueue(colony, TechnologyService.LIFE_FORM_BUILDINGS);
            assertThat(researchCommand.getFollowingAction().getCommand()).isInstanceOf(UpdateResearchCommand.class);
            assertThat(researchCommand.getFollowingAction().getSecondsToDelay()).isEqualTo(10L);
            assertThat(lifeformCommand.getFollowingAction().getCommand()).isInstanceOf(OpenPageCommand.class);
            assertThat(lifeformCommand.getFollowingAction().getSecondsToDelay()).isEqualTo(20L);
        }
    }

    @Test
    void colonyLoadCreatesReaderForEachExecution() {
        Core core = mock(Core.class);
        ColonyRepository colonies = mock(ColonyRepository.class);
        FleetRepository fleets = mock(FleetRepository.class);
        ExpressionService expressions = mock(ExpressionService.class);
        LoadColoniesProcessor processor = new LoadColoniesProcessor(core, colonies, fleets, expressions);
        Wd first = mock(Wd.class);
        Wd second = mock(Wd.class);
        when(colonies.findAll()).thenReturn(List.of());
        ColonyEntity previous = Core.getLastVisited();
        Core.setLastVisited(colony(99));
        List<List<?>> arguments = new ArrayList<>();

        try (var readers = mockConstruction(BaseGameInfoGIR.class,
                (reader, context) -> {
                    arguments.add(context.arguments());
                    when(reader.loadPlanetList()).thenReturn(List.of());
                })) {
            assertThat(processor.execute(first, new LoadColoniesCommand())).isEqualTo(NO_ISSUE);
            assertThat(processor.execute(second, new LoadColoniesCommand())).isEqualTo(NO_ISSUE);
            assertThat(readers.constructed()).hasSize(2);
            assertThat(arguments).containsExactly(List.of(first), List.of(second));
            verify(readers.constructed().get(0)).loadPlanetList();
            verify(readers.constructed().get(1)).loadPlanetList();
        } finally {
            Core.setLastVisited(previous);
        }
    }

    @Test
    void incompleteColonyReadDoesNotDeleteOrUpdateStoredColonies() {
        Core core = mock(Core.class);
        ColonyRepository colonies = mock(ColonyRepository.class);
        FleetRepository fleets = mock(FleetRepository.class);
        ExpressionService expressions = mock(ExpressionService.class);
        LoadColoniesProcessor processor = new LoadColoniesProcessor(core, colonies, fleets, expressions);
        when(colonies.findAll()).thenReturn(List.of(colony(1)));

        try (var readers = mockConstruction(BaseGameInfoGIR.class, (reader, context) ->
                when(reader.loadPlanetList()).thenThrow(new IllegalStateException("incomplete page")))) {
            assertThat(processor.execute(mock(Wd.class), new LoadColoniesCommand())).isEqualTo(OTHER);
            assertThat(readers.constructed()).hasSize(1);
        }

        verify(colonies, never()).delete(any());
        verify(colonies, never()).save(any());
        verifyNoInteractions(fleets, expressions, core);
    }

    @Test
    void readingDuplicateMessagesReturnsToOverviewWithTheSameSession() {
        ColonyRepository colonies = mock(ColonyRepository.class);
        MessageRepository messages = mock(MessageRepository.class);
        ReadMessageProcessor processor = new ReadMessageProcessor(mock(Core.class), colonies,
                mock(TargetRepository.class), mock(PlayerRepository.class), messages);
        Wd first = mock(Wd.class);
        Wd second = mock(Wd.class);
        GIUrl firstUrl = mock(GIUrl.class);
        GIUrl secondUrl = mock(GIUrl.class);
        ChromeDriver firstDriver = mock(ChromeDriver.class);
        ChromeDriver secondDriver = mock(ChromeDriver.class);
        WebElement firstLink = mock(WebElement.class);
        WebElement secondLink = mock(WebElement.class);
        when(first.url()).thenReturn(firstUrl);
        when(second.url()).thenReturn(secondUrl);
        when(first.getWebDriver()).thenReturn(firstDriver);
        when(second.getWebDriver()).thenReturn(secondDriver);
        when(firstDriver.findElements(By.tagName("a"))).thenReturn(List.of(firstLink));
        when(secondDriver.findElements(By.tagName("a"))).thenReturn(List.of(secondLink));
        when(firstLink.getAttribute("href")).thenReturn("http://127.0.0.1/?messageId=1");
        when(secondLink.getAttribute("href")).thenReturn("http://127.0.0.1/?messageId=2");
        when(messages.findByMessageId(anyLong())).thenReturn(Optional.of(new MessageEntity()));
        ColonyEntity firstColony = colony(1);
        ColonyEntity secondColony = colony(2);
        when(firstUrl.openComponent(OVERVIEW, null)).thenReturn(firstColony);
        when(secondUrl.openComponent(OVERVIEW, null)).thenReturn(secondColony);

        try (var sleep = mockStatic(SleepUtil.class)) {
            assertThat(processor.execute(first)).isEqualTo(NO_ISSUE);
            assertThat(processor.execute(second)).isEqualTo(NO_ISSUE);
        }

        verify(firstUrl).openMessages();
        verify(secondUrl).openMessages();
        verify(firstUrl).openComponent(OVERVIEW, null);
        verify(secondUrl).openComponent(OVERVIEW, null);
        verify(colonies).save(firstColony);
        verify(colonies).save(secondColony);
        verify(messages).findByMessageId(1L);
        verify(messages).findByMessageId(2L);
        verify(messages, never()).save(any());
    }

    private static ColonyEntity colony(int cp) {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = cp;
        colony.galaxy = 1;
        colony.system = 1;
        colony.position = cp;
        return colony;
    }
}
