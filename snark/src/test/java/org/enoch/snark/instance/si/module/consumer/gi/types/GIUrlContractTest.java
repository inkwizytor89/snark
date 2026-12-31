package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.common.type.UrlComponent;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.common.HashDecoder;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class GIUrlContractTest {

    private Wd wd;
    private ChromeDriver driver;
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

        wd = mock(Wd.class);
        driver = mock(ChromeDriver.class);
        when(wd.getWebDriver()).thenReturn(driver);
        when(wd.getUrl()).thenReturn("http://127.0.0.1/game");
        url = new GIUrl(wd);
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

        verify(driver).get("http://127.0.0.1/game?page=ingame&component=overview&cp=42");
        verify(wd).updateResources(colony);
        assertThat(colony.updated).isNotNull();
        assertThat(Core.getLastVisited()).isSameAs(colony);
    }

    @Test
    void openingSuppliesRefreshesResourcesProductionAndBothQueues() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.SUPPLIES, colony);

        verify(driver).get("http://127.0.0.1/game?page=ingame&component=supplies&cp=7");
        verify(wd).updateResources(colony);
        verify(wd).updateResourcesProducers(colony);
        verify(driver).findElements(By.id(TechnologyService.BUILDING));
        verify(driver).findElements(By.id(TechnologyService.SHIPYARD));
        assertThat(Core.getLastVisited()).isSameAs(colony);
    }

    @Test
    void openingFacilitiesRefreshesFacilitiesAndBuildingQueue() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.FACILITIES, colony);

        verify(wd).updateResources(colony);
        verify(wd).updateFacilities(colony);
        verify(driver).findElements(By.id(TechnologyService.BUILDING));
    }

    @Test
    void openingLifeformBuildingsRefreshesLifeformAndQueue() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.LFBUILDINGS, colony);

        verify(wd).updateResources(colony);
        verify(wd).updateLifeform(colony);
        verify(driver).findElements(By.id(TechnologyService.LIFE_FORM_BUILDINGS));
    }

    @Test
    void openingDefensesRefreshesDefensesAndShipyardQueue() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.DEFENSES, colony);

        verify(wd).updateResources(colony);
        verify(wd).updateDefence(colony);
        verify(driver).findElements(By.id(TechnologyService.SHIPYARD));
    }

    @Test
    void openingShipyardRefreshesFleet() {
        ColonyEntity colony = colony(7);

        url.openComponent(UrlComponent.SHIPYARD, colony);

        verify(wd).updateResources(colony);
        verify(wd).updateFleet(colony);
    }

    @Test
    void openingFleetComponentRefreshesFleetAndSlotCounts() {
        ColonyEntity colony = colony(7);
        WebElement slots = mock(WebElement.class);
        when(driver.findElement(By.id("slots"))).thenReturn(slots);
        when(slots.getText()).thenReturn("Fleet 2 / 10 Expedition 1 / 4");

        url.openComponent(UrlComponent.FLEETDISPATCH, colony);

        verify(wd).updateResources(colony);
        verify(wd).updateFleet(colony);
        assertThat(Navigator.getFleetFreeSlots()).isEqualTo(8);
        assertThat(Navigator.getExpeditionFreeSlots()).isEqualTo(3);
    }

    @Test
    void malformedSlotCountDoesNotPartiallyUpdateNavigator() {
        Navigator.setFleetCount(3);
        Navigator.setFleetMax(10);
        Navigator.setExpeditionCount(1);
        Navigator.setExpeditionMax(4);
        WebElement slots = mock(WebElement.class);
        when(driver.findElement(By.id("slots"))).thenReturn(slots);
        when(slots.getText()).thenReturn("Fleet 2 / 10 Expedition 1 / 99999999999999999999");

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
        WebElement slots = mock(WebElement.class);
        when(driver.findElement(By.id("slots"))).thenReturn(slots);
        when(slots.getText()).thenReturn("Loading");

        assertThatThrownBy(() -> url.openComponent(UrlComponent.FLEETDISPATCH, colony))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Fleet slot counts");

        verify(wd, never()).updateFleet(colony);
    }

    @Test
    void openingGalaxyUpdatesLastColonyAndResources() {
        ColonyEntity colony = colony(23);
        Core.setLastVisited(colony);

        assertThat(url.openGalaxy(new SystemView(2, 101), null)).isSameAs(colony);

        var navigation = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(driver).get(navigation.capture());
        URI target = URI.create(navigation.getValue());
        assertThat(target.resolve(target.getPath()).toString()).isEqualTo("http://127.0.0.1/game");
        assertThat(target.getRawQuery().split("&"))
                .containsExactlyInAnyOrder("page=ingame", "component=galaxy", "cp=23", "galaxy=2", "system=101");
        verify(wd).updateResources(colony);
        assertThat(colony.updated).isNotNull();
        assertThat(Core.getLastVisited()).isSameAs(colony);
    }

    @ParameterizedTest
    @CsvSource({"PLANET,1", "MOON,3", "DEBRIS,2"})
    void openingFleetDispatchIncludesTargetAndUpdatesFleet(ColonyType type, int expectedType) {
        ColonyEntity colony = colony(12);
        WebElement slots = mock(WebElement.class);
        when(driver.findElement(By.id("slots"))).thenReturn(slots);
        when(slots.getText()).thenReturn("Fleet 2 / 10 Expedition 1 / 4");

        url.openSendFleetView(colony, new Planet(3, 201, 9, type), Mission.TRANSPORT);

        var navigation = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(driver).get(navigation.capture());
        URI target = URI.create(navigation.getValue());
        assertThat(target.resolve(target.getPath()).toString()).isEqualTo("http://127.0.0.1/game");
        assertThat(target.getRawQuery().split("&"))
                .containsExactlyInAnyOrder("page=ingame", "component=fleetdispatch", "cp=12",
                        "galaxy=3", "system=201", "position=9", "type=" + expectedType, "mission=3");
        verify(wd).updateResources(colony);
        verify(wd).updateFleet(colony);
        assertThat(Navigator.getFleetCount()).isEqualTo(2);
        assertThat(Navigator.getFleetFreeSlots()).isEqualTo(8);
        assertThat(Navigator.getExpeditionCount()).isEqualTo(1);
        assertThat(Navigator.getExpeditionMax()).isEqualTo(4);
    }

    @Test
    void openingResearchRefreshesResearchAndQueue() {
        PlayerEntity player = new PlayerEntity();

        url.openResearch(player);

        verify(driver).get("http://127.0.0.1/game?page=ingame&component=research");
        verify(wd).updateResearch(player);
        verify(driver).findElements(By.id(TechnologyService.RESEARCH));
        assertThat(player.updated).isNotNull();
    }

    @Test
    void openingMessagesOnlyNavigates() {
        url.openMessages();

        verify(driver).get("http://127.0.0.1/game?page=ingame&component=messages");
        verify(wd, never()).updateResources(any());
        verify(wd, never()).updateFleet(any());
        verify(driver, times(1)).get(anyString());
    }

    @Test
    void openingMessagesFallsBackToServerAddressInHash() {
        when(wd.getUrl()).thenReturn(null);
        when(wd.getHash()).thenReturn(HashDecoder.encode("server;http://127.0.0.1/game"));

        url.openMessages();

        verify(driver).get("http://127.0.0.1/game?page=ingame&component=messages");
    }

    @Test
    void openingHighScoreUsesSiteParameter() {
        url.openHighScore("2");

        verify(driver).get("http://127.0.0.1/game?page=highscore&site=2");
    }

    private static ColonyEntity colony(int cp) {
        ColonyEntity colony = new ColonyEntity();
        colony.cp = cp;
        return colony;
    }
}
