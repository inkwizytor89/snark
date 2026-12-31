package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.model.exception.FleetIsCurrentlyInCombatException;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.TechnologyService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GameStateReaderTest {
    private final BrowserNode root = mock(BrowserNode.class);
    private final GameStateReader reader = new GameStateReader(root);

    @Test
    void updatesAllResourcesFromTheirRawValues() {
        BrowserNode resources = mock(BrowserNode.class);
        when(root.findId("resources")).thenReturn(resources);
        for (String id : List.of("metal", "crystal", "deuterium", "energy")) {
            BrowserNode node = mock(BrowserNode.class);
            when(resources.findId("resources_" + id)).thenReturn(node);
            when(node.attribute("data-raw")).thenReturn(id.equals("energy") ? "-5" : "1234");
        }
        ColonyEntity colony = new ColonyEntity();
        reader.updateResources(colony);
        assertThat(colony.metal).isEqualTo(1234L);
        assertThat(colony.crystal).isEqualTo(1234L);
        assertThat(colony.deuterium).isEqualTo(1234L);
        assertThat(colony.energy).isEqualTo(-5L);
    }

    @Test
    void incompleteResourcesDoNotPartiallyUpdateColony() {
        BrowserNode resources = mock(BrowserNode.class);
        BrowserNode value = mock(BrowserNode.class);
        when(root.findId("resources")).thenReturn(resources);
        when(resources.findId(anyString())).thenReturn(value);
        when(value.attribute("data-raw")).thenReturn("123", "456", "invalid");
        ColonyEntity colony = new ColonyEntity();
        colony.metal = 1L;
        colony.crystal = 2L;
        colony.deuterium = 3L;
        colony.energy = 4L;

        assertThatThrownBy(() -> reader.updateResources(colony)).isInstanceOf(NumberFormatException.class);
        assertThat(colony.metal).isEqualTo(1L);
        assertThat(colony.crystal).isEqualTo(2L);
        assertThat(colony.deuterium).isEqualTo(3L);
        assertThat(colony.energy).isEqualTo(4L);
    }

    @Test
    void readsPlanetAndMoonFacilitiesAndResearch() {
        BrowserNode technologies = mock(BrowserNode.class);
        BrowserNode technology = mock(BrowserNode.class);
        BrowserNode level = mock(BrowserNode.class);
        when(root.findId("technologies")).thenReturn(technologies);
        when(technologies.findClass(anyString())).thenReturn(technology);
        when(technology.findClass("level")).thenReturn(level);
        when(level.text()).thenReturn("4");
        ColonyEntity planet = new ColonyEntity();
        planet.type = ColonyType.PLANET;
        ColonyEntity moon = new ColonyEntity();
        moon.type = ColonyType.MOON;
        PlayerEntity player = new PlayerEntity();

        reader.updateFacilities(planet);
        reader.updateFacilities(moon);
        reader.updateResearch(player);

        assertThat(planet.roboticsFactory).isEqualTo(4L);
        assertThat(planet.naniteFactory).isEqualTo(4L);
        assertThat(moon.jumpGate).isEqualTo(4L);
        assertThat(player.energyTechnology).isEqualTo(4L);
        assertThat(player.armorTechnology).isEqualTo(4L);
        verify(technologies).findClass("naniteFactory");
        verify(technologies).findClass("jumpGate");
    }

    @Test
    void invalidFacilityLevelDoesNotPartiallyUpdateColony() {
        BrowserNode technologies = mock(BrowserNode.class);
        BrowserNode technology = mock(BrowserNode.class);
        BrowserNode level = mock(BrowserNode.class);
        when(root.findId("technologies")).thenReturn(technologies);
        when(technologies.findClass(anyString())).thenReturn(technology);
        when(technology.findClass("level")).thenReturn(level);
        when(level.text()).thenReturn("0", "invalid");
        when(level.attribute("data-value")).thenReturn(null);
        ColonyEntity colony = new ColonyEntity();
        colony.type = ColonyType.PLANET;
        colony.roboticsFactory = 7L;
        colony.shipyard = 8L;

        assertThatThrownBy(() -> reader.updateFacilities(colony))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("shipyard");
        assertThat(colony.roboticsFactory).isEqualTo(7L);
        assertThat(colony.shipyard).isEqualTo(8L);
    }

    @Test
    void incompleteFleetDoesNotPartiallyUpdateColony() {
        BrowserNode technologies = mock(BrowserNode.class);
        BrowserNode technology = mock(BrowserNode.class);
        BrowserNode amount = mock(BrowserNode.class);
        when(root.findId("technologies")).thenReturn(technologies);
        when(technologies.findClass(anyString())).thenReturn(technology);
        when(technology.findClass("amount")).thenReturn(amount);
        when(amount.text()).thenReturn("5", "invalid");
        ColonyEntity colony = new ColonyEntity();
        colony.fighterLight = 7L;
        colony.fighterHeavy = 8L;

        assertThatThrownBy(() -> reader.updateFleet(colony)).isInstanceOf(NumberFormatException.class);
        assertThat(colony.fighterLight).isEqualTo(7L);
        assertThat(colony.fighterHeavy).isEqualTo(8L);
    }

    @Test
    void incompleteLifeformDoesNotPartiallyUpdateColony() {
        BrowserNode technologies = mock(BrowserNode.class);
        BrowserNode technology = mock(BrowserNode.class);
        BrowserNode level = mock(BrowserNode.class);
        when(root.findAllClass("lifeformTech14101")).thenReturn(List.of(technologies));
        when(root.findId("technologies")).thenReturn(technologies);
        when(technologies.findClass(anyString())).thenReturn(technology);
        when(technology.findClass("level")).thenReturn(level);
        when(level.text()).thenReturn("5", "invalid");
        ColonyEntity colony = new ColonyEntity();
        colony.lifeformTech14101 = 7L;
        colony.lifeformTech14102 = 8L;

        assertThatThrownBy(() -> reader.updateLifeform(colony)).isInstanceOf(IllegalStateException.class);
        assertThat(colony.lifeformTech14101).isEqualTo(7L);
        assertThat(colony.lifeformTech14102).isEqualTo(8L);
    }

    @Test
    void readsZeroLifeformLevels() {
        BrowserNode technologies = mock(BrowserNode.class);
        BrowserNode technology = mock(BrowserNode.class);
        BrowserNode level = mock(BrowserNode.class);
        when(root.findAllClass("lifeformTech14101")).thenReturn(List.of(technologies));
        when(root.findId("technologies")).thenReturn(technologies);
        when(technologies.findClass(anyString())).thenReturn(technology);
        when(technology.findClass("level")).thenReturn(level);
        when(level.text()).thenReturn("0");
        ColonyEntity colony = new ColonyEntity();
        colony.lifeformTech14101 = 7L;
        colony.lifeformTech14112 = 8L;

        reader.updateLifeform(colony);

        assertThat(colony.lifeformTech14101).isZero();
        assertThat(colony.lifeformTech14112).isZero();
        verify(technologies).findClass("lifeformTech14112");
    }

    @Test
    void fleetWarningDistinguishesCombatFromEmptyFleet() {
        BrowserNode warning = mock(BrowserNode.class);
        BrowserNode paragraph = mock(BrowserNode.class);
        when(root.findAllId("warning")).thenReturn(List.of(warning));
        when(warning.findTag("p")).thenReturn(paragraph);
        ColonyEntity colony = new ColonyEntity();
        colony.fighterLight = 9L;

        when(paragraph.text()).thenReturn("No ships");
        reader.updateFleet(colony);
        assertThat(colony.fighterLight).isZero();
        assertThat(colony.espionageProbe).isZero();

        when(paragraph.text()).thenReturn("Fleet in combat.");
        assertThatThrownBy(() -> reader.updateFleet(colony))
                .isInstanceOf(FleetIsCurrentlyInCombatException.class);
    }

    @Test
    void readsFleetDefenceAndProducersUsingExistingAmountFormatting() {
        BrowserNode technologies = mock(BrowserNode.class);
        BrowserNode technology = mock(BrowserNode.class);
        BrowserNode amount = mock(BrowserNode.class);
        BrowserNode level = mock(BrowserNode.class);
        when(root.findId("technologies")).thenReturn(technologies);
        when(technologies.findClass(anyString())).thenReturn(technology);
        when(technology.findClass("amount")).thenReturn(amount);
        when(technology.findClass("level")).thenReturn(level);
        when(amount.text()).thenReturn("1.234");
        when(level.text()).thenReturn("not numeric");
        when(level.attribute("data-value")).thenReturn("12");
        ColonyEntity colony = new ColonyEntity();

        reader.updateFleet(colony);
        reader.updateDefence(colony);
        reader.updateResourcesProducers(colony);

        assertThat(colony.fighterLight).isEqualTo(1234L);
        assertThat(colony.espionageProbe).isEqualTo(1234L);
        assertThat(colony.rocketLauncher).isEqualTo(1234L);
        assertThat(colony.shieldDomeLarge).isEqualTo(1234L);
        assertThat(colony.metalMine).isEqualTo(12L);
        assertThat(colony.solarSatellite).isEqualTo(1234L);
    }

    @Test
    void updatesOrClearsQueueWithoutTreatingMissingQueueAsEmpty() {
        String queueType = TechnologyService.BUILDING;
        ColonyEntity colony = new ColonyEntity();
        TechnologyService service = mock(TechnologyService.class);
        BrowserNode queue = mock(BrowserNode.class);
        BrowserNode time = mock(BrowserNode.class);
        BrowserNode data = mock(BrowserNode.class);
        BrowserNode link = mock(BrowserNode.class);
        try (var singleton = mockStatic(TechnologyService.class)) {
            singleton.when(TechnologyService::getInstance).thenReturn(service);
            when(root.findAllId(queueType)).thenReturn(List.of(), List.of(queue), List.of(queue));
            when(queue.findAllClass("data")).thenReturn(List.of(), List.of(data));
            when(queue.findTag("time")).thenReturn(time);
            when(time.attribute("datetime")).thenReturn("PT15S");
            when(data.findTag("a")).thenReturn(link);
            when(link.attribute("onclick")).thenReturn("open(1);");

            assertThat(reader.updateQueue(colony, queueType)).isNull();
            verifyNoInteractions(service);
            assertThat(reader.updateQueue(colony, queueType)).isNull();
            verify(service).clean(colony, queueType);
            assertThat(reader.updateQueue(colony, queueType)).isEqualTo(15L);
            verify(service).update(eq(colony), eq(queueType), any(), eq(Building.metalMine));
        }
    }
}
