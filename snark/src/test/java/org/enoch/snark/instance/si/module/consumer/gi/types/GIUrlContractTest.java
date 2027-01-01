package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.common.type.UrlComponent;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.si.Core;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class GIUrlContractTest {

    private GamePage page;
    private GIUrl url;
    private ColonyEntity previousColony;
    private int fleetCount;
    private int fleetMax;
    private int expeditionCount;
    private int expeditionMax;

    @BeforeEach
    void setUp() {
        previousColony = Core.getLastVisited();
        fleetCount = Navigator.getFleetCount();
        fleetMax = Navigator.getFleetFreeSlots() + fleetCount;
        expeditionCount = Navigator.getExpeditionCount();
        expeditionMax = Navigator.getExpeditionMax();

        page = mock(GamePage.class);
        when(page.baseUrl()).thenReturn("http://127.0.0.1/game");
        url = new GIUrl(page);
    }

    @AfterEach
    void restoreSharedState() {
        Core.setLastVisited(previousColony);
        Navigator.setFleetCount(fleetCount);
        Navigator.setFleetMax(fleetMax);
        Navigator.setExpeditionCount(expeditionCount);
        Navigator.setExpeditionMax(expeditionMax);
    }

    @Test
    void openingOverviewUsesLastColonyAndRefreshesResources() {
        ColonyEntity colony = colony(42);
        Core.setLastVisited(colony);

        assertThat(url.openComponent(UrlComponent.OVERVIEW, null)).isSameAs(colony);

        verify(page).navigate("http://127.0.0.1/game?page=ingame&component=overview&cp=42");
        verify(page).updateResources(colony);
        assertThat(colony.updated).isNotNull();
        assertThat(Core.getLastVisited()).isSameAs(colony);
    }

    @Test
    void openingSuppliesRefreshesResourcesProductionAndBothQueues() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.SUPPLIES, colony);

        verify(page).navigate("http://127.0.0.1/game?page=ingame&component=supplies&cp=7");
        verify(page).updateResources(colony);
        verify(page).updateResourcesProducers(colony);
        verify(page).updateQueue(colony, TechnologyService.BUILDING);
        verify(page).updateQueue(colony, TechnologyService.SHIPYARD);
        assertThat(Core.getLastVisited()).isSameAs(colony);
    }

    @Test
    void openingFacilitiesRefreshesFacilitiesAndBuildingQueue() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.FACILITIES, colony);

        verify(page).updateResources(colony);
        verify(page).updateFacilities(colony);
        verify(page).updateQueue(colony, TechnologyService.BUILDING);
    }

    @Test
    void openingLifeformBuildingsRefreshesLifeformAndQueue() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.LFBUILDINGS, colony);

        verify(page).updateResources(colony);
        verify(page).updateLifeform(colony);
        verify(page).updateQueue(colony, TechnologyService.LIFE_FORM_BUILDINGS);
    }

    @Test
    void openingDefensesRefreshesDefensesAndShipyardQueue() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.DEFENSES, colony);

        verify(page).updateResources(colony);
        verify(page).updateDefence(colony);
        verify(page).updateQueue(colony, TechnologyService.SHIPYARD);
    }

    @Test
    void openingShipyardRefreshesFleet() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.SHIPYARD, colony);

        verify(page).updateResources(colony);
        verify(page).updateFleet(colony);
    }

    @Test
    void openingFleetComponentRefreshesFleetAndSlotCounts() {
        ColonyEntity colony = colony(7);
        when(page.fleetSlots()).thenReturn("Fleet 2 / 10 Expedition 1 / 4");

        url.openComponent(UrlComponent.FLEETDISPATCH, colony);

        verify(page).updateResources(colony);
        verify(page).updateFleet(colony);
        assertThat(Navigator.getFleetFreeSlots()).isEqualTo(8);
        assertThat(Navigator.getExpeditionFreeSlots()).isEqualTo(3);
    }

    @Test
    void malformedSlotCountDoesNotPartiallyUpdateNavigator() {
        Navigator.setFleetCount(3);
        Navigator.setFleetMax(10);
        Navigator.setExpeditionCount(1);
        Navigator.setExpeditionMax(4);
        when(page.fleetSlots()).thenReturn("Fleet 2 / 10 Expedition 1 / 99999999999999999999");

        assertThatThrownBy(url::loadFleetStatus)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("supported range");

        assertThat(Navigator.getFleetCount()).isEqualTo(3);
        assertThat(Navigator.getFleetFreeSlots()).isEqualTo(7);
        assertThat(Navigator.getExpeditionCount()).isEqualTo(1);
        assertThat(Navigator.getExpeditionMax()).isEqualTo(4);
    }

    @Test
    void missingSlotCountsStopFleetPageRefresh() {
        ColonyEntity colony = colony(7);
        when(page.fleetSlots()).thenReturn("Loading");

        assertThatThrownBy(() -> url.openComponent(UrlComponent.FLEETDISPATCH, colony))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Fleet slot counts");

        verify(page, never()).updateFleet(colony);
    }

    @Test
    void openingGalaxyUpdatesLastColonyAndResources() {
        ColonyEntity colony = colony(23);
        Core.setLastVisited(colony);

        assertThat(url.openGalaxy(new SystemView(2, 101), null)).isSameAs(colony);

        var navigation = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(page).navigate(navigation.capture());
        URI target = URI.create(navigation.getValue());
        assertThat(target.resolve(target.getPath()).toString()).isEqualTo("http://127.0.0.1/game");
        assertThat(target.getRawQuery().split("&"))
                .containsExactlyInAnyOrder("page=ingame", "component=galaxy", "cp=23", "galaxy=2", "system=101");
        verify(page).updateResources(colony);
        assertThat(colony.updated).isNotNull();
        assertThat(Core.getLastVisited()).isSameAs(colony);
    }

    @ParameterizedTest
    @CsvSource({"PLANET,1", "MOON,3", "DEBRIS,2"})
    void openingFleetDispatchIncludesTargetAndUpdatesFleet(ColonyType type, int expectedType) {
        ColonyEntity colony = colony(12);
        when(page.fleetSlots()).thenReturn("Fleet 2 / 10 Expedition 1 / 4");

        url.openSendFleetView(colony, new Planet(3, 201, 9, type), Mission.TRANSPORT);

        var navigation = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(page).navigate(navigation.capture());
        URI target = URI.create(navigation.getValue());
        assertThat(target.resolve(target.getPath()).toString()).isEqualTo("http://127.0.0.1/game");
        assertThat(target.getRawQuery().split("&"))
                .containsExactlyInAnyOrder("page=ingame", "component=fleetdispatch", "cp=12",
                        "galaxy=3", "system=201", "position=9", "type=" + expectedType, "mission=3");
        verify(page).updateResources(colony);
        verify(page).updateFleet(colony);
        assertThat(Navigator.getFleetCount()).isEqualTo(2);
        assertThat(Navigator.getFleetFreeSlots()).isEqualTo(8);
        assertThat(Navigator.getExpeditionCount()).isEqualTo(1);
        assertThat(Navigator.getExpeditionMax()).isEqualTo(4);
    }

    @Test
    void anomalyFleetDispatchUsesAnomalyDestinationType() {
        ColonyEntity colony = colony(12);
        when(page.fleetSlots()).thenReturn("Fleet 2 / 10 Expedition 1 / 4");

        url.openSendFleetView(colony, new Planet(4, 155, 15), Mission.ANOMALY);

        var navigation = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(page).navigate(navigation.capture());
        assertThat(URI.create(navigation.getValue()).getRawQuery().split("&"))
                .containsExactlyInAnyOrder("page=ingame", "component=fleetdispatch", "cp=12",
                        "galaxy=4", "system=155", "position=15", "type=4", "mission=14");
    }

    @ParameterizedTest
    @CsvSource({"MISSIONS,missions", "SCANNER,scanner"})
    void opensOrionTabForRequestedColony(GIUrl.OrionTab tab, String expectedTab) {
        url.openOrion(colony(12), tab);
        var navigation = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(page).navigate(navigation.capture());
        assertThat(URI.create(navigation.getValue()).getRawQuery().split("&"))
                .containsExactlyInAnyOrder("page=ingame", "component=orion", "cp=12", "tab=" + expectedTab);
    }

    @Test
    void openingResearchRefreshesResearchAndQueue() {
        PlayerEntity player = new PlayerEntity();

        url.openResearch(player);

        verify(page).navigate("http://127.0.0.1/game?page=ingame&component=research");
        verify(page).updateResearch(player);
        verify(page).updateQueue(null, TechnologyService.RESEARCH);
        assertThat(player.updated).isNotNull();
    }

    @Test
    void openingMessagesOnlyNavigates() {
        url.openMessages();

        verify(page).navigate("http://127.0.0.1/game?page=ingame&component=messages");
        verify(page, never()).updateResources(any());
        verify(page, never()).updateFleet(any());
        verify(page, times(1)).navigate(anyString());
    }

    @Test
    void openingHighScoreUsesSiteParameter() {
        url.openHighScore("2");

        verify(page).navigate("http://127.0.0.1/game?page=highscore&site=2");
    }

    private static ColonyEntity colony(int cp) {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = cp;
        return colony;
    }
}
