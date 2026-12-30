package org.enoch.snark.st.infrastructure;

import org.enoch.common.type.Ship;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class CoordinateBuilderSystemTest extends ThreadSystemTest {
    @Test
    void buildsAndPersistsIndependentColoniesWithOptionalData() {
        var first = new CoordinateBuilder("m_1_2_3", colonies)
                .ships("explorer:3,transporterLarge:10")
                .resources("m100 c200 d300")
                .buildings(Map.of(Building.metalMine, 12L, Building.moonbase, 4L))
                .configure(colony -> colony.tags = "fixture")
                .build();
        var second = new CoordinateBuilder(new Planet(1, 2, 3), colonies)
                .buildings(Map.of(Building.metalMine, 5L)).build();
        var debris = new CoordinateBuilder("d_1_2_3", colonies).build();

        assertThat(first.cp).isNotEqualTo(second.cp).isNotEqualTo(debris.cp);
        var stored = colonies.findById(first.id).orElseThrow();
        assertThat(stored.toPlanet()).isEqualTo(new Planet(1, 2, 3, ColonyType.MOON));
        assertThat(stored.getShipsMap().shipCount(Ship.explorer)).isEqualTo(3);
        assertThat(stored.getShipsMap().shipCount(Ship.transporterLarge)).isEqualTo(10);
        assertThat(stored.metal).isEqualTo(100);
        assertThat(stored.crystal).isEqualTo(200);
        assertThat(stored.deuterium).isEqualTo(300);
        assertThat(stored.metalMine).isEqualTo(12);
        assertThat(stored.moonbase).isEqualTo(4);
        assertThat(stored.tags).isEqualTo("fixture");
        assertThat(colonies.findById(second.id).orElseThrow().type).isEqualTo(ColonyType.PLANET);
        assertThat(colonies.findById(second.id).orElseThrow().metalMine).isEqualTo(5);
        assertThat(colonies.findById(debris.id).orElseThrow().type).isEqualTo(ColonyType.DEBRIS);
    }

    @Test
    void assignsUniqueCpEvenWhenExistingDataUsesThatValue() {
        var first = new CoordinateBuilder("p_1_1_1", colonies).build();
        var existing = new CoordinateBuilder("p_1_1_2", colonies).configure(colony -> colony.cp = 3).build();
        var next = new CoordinateBuilder("p_1_1_3", colonies).build();
        var afterGap = new CoordinateBuilder("p_1_1_4", colonies).build();
        assertThat(first.cp).isEqualTo(1);
        assertThat(existing.cp).isEqualTo(3);
        assertThat(next.cp).isEqualTo(2);
        assertThat(afterGap.cp).isEqualTo(4);
    }

    @Test
    void acceptsTypedValuesAndCopiesBuildingLevels() {
        var buildings = new HashMap<>(Map.of(Building.sensorPhalanx, 2L));
        var builder = new CoordinateBuilder("m_1_2_3", colonies)
                .ships(ShipsMap.parse("explorer:2"))
                .resources(new Resources(10, 20, 30))
                .buildings(buildings);
        buildings.put(Building.sensorPhalanx, 7L);

        var stored = colonies.findById(builder.build().id).orElseThrow();
        assertThat(stored.getShipsMap().shipCount(Ship.explorer)).isEqualTo(2);
        assertThat(stored.metal).isEqualTo(10);
        assertThat(stored.crystal).isEqualTo(20);
        assertThat(stored.deuterium).isEqualTo(30);
        assertThat(stored.sensorPhalanx).isEqualTo(2);
    }

    @Test
    void rejectsInvalidFixtureValues() {
        assertThatIllegalArgumentException().isThrownBy(() -> new CoordinateBuilder("x_1_2_3", colonies));
        assertThatIllegalArgumentException().isThrownBy(() -> new CoordinateBuilder("p_1_2_3", colonies).ships(ShipsMap.ALL_SHIPS));
        assertThatIllegalArgumentException().isThrownBy(() -> new CoordinateBuilder("p_1_2_3", colonies).ships("all"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CoordinateBuilder("p_1_2_3", colonies).ships("explorer:-1"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CoordinateBuilder("p_1_2_3", colonies).resources(new Resources(-1, 0, 0)));
        Resources incomplete = new Resources();
        incomplete.metal = null;
        assertThatIllegalArgumentException().isThrownBy(() -> new CoordinateBuilder("p_1_2_3", colonies).resources(incomplete));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CoordinateBuilder("p_1_2_3", colonies).resources("all"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CoordinateBuilder("p_1_2_3", colonies).buildings(Map.of(Building.metalMine, -1L)));
    }
}
