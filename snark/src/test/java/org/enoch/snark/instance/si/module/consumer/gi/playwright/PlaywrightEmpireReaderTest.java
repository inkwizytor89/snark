package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlanetEntity;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader.EmpireSnapshot;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaywrightEmpireReaderTest {
    private static final Map<String, Integer> PLANET_SUPPLY = mappings(
            "metalMine=1", "crystalMine=2", "deuteriumSynthesizer=3", "solarPlant=4",
            "fusionPlant=12", "metalStorage=22", "crystalStorage=23", "deuteriumStorage=24");
    private static final Map<String, Integer> MOON_SUPPLY = mappings(
            "metalStorage=22", "crystalStorage=23", "deuteriumStorage=24");
    private static final Map<String, Integer> PLANET_STATION = mappings(
            "roboticsFactory=14", "naniteFactory=15", "shipyard=21", "researchLaboratory=31",
            "terraformer=33", "allianceDepot=34", "repairDock=36", "missileSilo=44");
    private static final Map<String, Integer> MOON_STATION = mappings(
            "roboticsFactory=14", "shipyard=21", "moonbase=41", "sensorPhalanx=42", "jumpGate=43");
    private static final Map<String, Integer> DEFENSES = mappings(
            "rocketLauncher=401", "laserCannonLight=402", "laserCannonHeavy=403", "gaussCannon=404",
            "ionCannon=405", "plasmaCannon=406", "shieldDomeSmall=407", "shieldDomeLarge=408",
            "missileInterceptor=502", "missileInterplanetary=503");
    private static final Map<String, Integer> SHIPS = mappings(
            "transporterSmall=202", "transporterLarge=203", "fighterLight=204", "fighterHeavy=205",
            "cruiser=206", "battleship=207", "colonyShip=208", "recycler=209", "espionageProbe=210",
            "bomber=211", "solarSatellite=212", "destroyer=213", "deathstar=214", "interceptor=215",
            "reaper=218", "explorer=219");
    private static final Map<String, Integer> RESEARCH = mappings(
            "espionageTechnology=106", "computerTechnology=108", "weaponsTechnology=109",
            "shieldingTechnology=110", "armorTechnology=111", "energyTechnology=113",
            "hyperspaceTechnology=114", "combustionDriveTechnology=115", "impulseDriveTechnology=117",
            "hyperspaceDriveTechnology=118", "laserTechnology=120", "ionTechnology=121",
            "plasmaTechnology=122", "researchNetworkTechnology=123", "astrophysicsTechnology=124",
            "gravitonTechnology=199");

    @Test
    void parsesEveryPersistedPlanetValueAndPlayerResearch() throws Exception {
        EmpireSnapshot snapshot = PlaywrightEmpireReader.parse(empirePage(ColonyType.PLANET), ColonyType.PLANET);
        ColonyEntity planet = snapshot.colonies().getFirst();

        assertThat(snapshot.colonies()).hasSize(1);
        assertThat(planet.cp).isEqualTo(12345);
        assertThat(planet.getCordinate()).isEqualTo("[1:2:3]");

        Map<String, Long> expected = new LinkedHashMap<>();
        expected.put("metal", 1_234L);
        expected.put("crystal", 2_345L);
        expected.put("deuterium", 3_456L);
        expected.put("energy", 987L);
        addExpectedValues(expected, PLANET_SUPPLY);
        addExpectedValues(expected, PLANET_STATION);
        addExpectedValues(expected, DEFENSES);
        addExpectedValues(expected, SHIPS);
        for (int race = 1; race <= 4; race++) {
            for (int building = 1; building <= 12; building++) {
                int id = 10100 + race * 1000 + building;
                expected.put("lifeformTech" + id, id * 10L);
            }
        }
        assertEntityValues(planet, expected);

        assertThat(snapshot.research()).hasSize(RESEARCH.size());
        RESEARCH.forEach((field, id) -> assertThat(snapshot.research())
                .containsEntry(field, id * 10L));
    }

    @Test
    void parsesEveryPersistedMoonValueWithoutInventingEnergyOrPlanetBuildings() throws Exception {
        EmpireSnapshot snapshot = PlaywrightEmpireReader.parse(empirePage(ColonyType.MOON), ColonyType.MOON);
        ColonyEntity moon = snapshot.colonies().getFirst();

        assertThat(snapshot.colonies()).hasSize(1);
        assertThat(moon.cp).isEqualTo(12345);
        assertThat(moon.type).isEqualTo(ColonyType.MOON);

        Map<String, Long> expected = new LinkedHashMap<>();
        expected.put("metal", 1_234L);
        expected.put("crystal", 2_345L);
        expected.put("deuterium", 3_456L);
        addExpectedValues(expected, MOON_SUPPLY);
        addExpectedValues(expected, MOON_STATION);
        addExpectedValues(expected, DEFENSES);
        addExpectedValues(expected, SHIPS);
        assertEntityValues(moon, expected);
        assertThat(moon.energy).isNull();
        assertThat(moon.metalMine).isNull();
        assertThat(moon.moonbase).isEqualTo(410L);
        RESEARCH.forEach((field, id) -> assertThat(snapshot.research())
                .containsEntry(field, id * 10L));
    }

    @Test
    void parsesNegativePlanetEnergyAndRejectsIncompleteEmpireColumns() {
        String html = empirePage(ColonyType.PLANET);

        ColonyEntity planet = PlaywrightEmpireReader.parse(
                html.replace("+987", "-987"), ColonyType.PLANET).colonies().getFirst();
        assertThat(planet.energy).isEqualTo(-987L);

        assertThatThrownBy(() -> PlaywrightEmpireReader.parse(
                html.replace(">1234<", ">not-a-number<"), ColonyType.PLANET))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PlaywrightEmpireReader.parse(
                html.replace("<div class=\"values resources\">", "<div class=\"values missing\">"),
                ColonyType.PLANET))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void acceptsNoMoonsOnlyWhenTheSummaryGridIsPresent() {
        String html = emptyMoonEmpirePage();

        assertThat(PlaywrightEmpireReader.parse(html, ColonyType.MOON).colonies()).isEmpty();
        assertThatThrownBy(() -> PlaywrightEmpireReader.parse("<div id=\"empire\"></div>", ColonyType.MOON))
                .isInstanceOf(IllegalStateException.class);
    }

    private static String empirePage(ColonyType type) {
        StringBuilder html = new StringBuilder("""
                <div id="empire">
                  <div class="planetWrapper">
                    <div id="planet12345" class="planet">
                      <div class="planetData">
                        <div class="planetDataTop odd"><ul><li class="coords textLeft">
                          <a href="https://game.example/game/index.php?page=overview&amp;cp=12345">[1:2:3]</a>
                        </li></ul></div>
                """);
        if (type == ColonyType.PLANET) {
            html.append("""
                        <div class="planetDataTop energyRow"><ul><li class="coords textRight">
                          <span class="overmark">+987</span>
                        </li></ul></div>
                    """);
        } else {
            html.append("""
                        <div class="planetDataTop energyRow"><ul><li class="coords textRight">8.602km</li></ul></div>
                    """);
        }
        html.append("""
                      </div>
                    </div>
                    <div id="planet0" class="planet summary"></div>
                  </div>
                """);

        appendResourceCategory(html, Map.of(
                "metal", 1_234L, "crystal", 2_345L, "deuterium", 3_456L));
        appendCategory(html, "supply", values(type == ColonyType.PLANET ? PLANET_SUPPLY : MOON_SUPPLY));
        appendCategory(html, "station", values(type == ColonyType.PLANET ? PLANET_STATION : MOON_STATION));
        appendCategory(html, "defence", values(DEFENSES));
        appendCategory(html, "research", values(RESEARCH));
        appendCategory(html, "ships", values(SHIPS));
        if (type == ColonyType.PLANET) {
            for (int race = 1; race <= 4; race++) {
                Map<Integer, Long> buildings = new LinkedHashMap<>();
                for (int building = 1; building <= 12; building++) {
                    int id = 10100 + race * 1000 + building;
                    buildings.put(id, id * 10L);
                }
                appendCategory(html, "lifeform" + race + "buildings", buildings);
            }
        }
        return html.append("</div>").toString();
    }

    private static String emptyMoonEmpirePage() {
        StringBuilder html = new StringBuilder("""
                <div id="empire"><div class="planetWrapper">
                  <div id="planet0" class="planet summary"></div>
                </div>
                """);
        for (String category : List.of("resources", "supply", "station", "defence", "research", "ships")) {
            html.append("<div class=\"values ").append(category).append("\"></div>");
        }
        return html.append("</div>").toString();
    }

    private static void appendCategory(StringBuilder html, String category, Map<Integer, Long> values) {
        html.append("<div class=\"values ").append(category).append("\">");
        values.forEach((id, value) -> html.append("<div class=\"").append(id).append("\">")
                .append(value).append("</div>"));
        html.append("</div><div class=\"values ").append(category).append("\"></div>");
    }

    private static void appendResourceCategory(StringBuilder html, Map<String, Long> values) {
        html.append("<div class=\"values resources\">");
        values.forEach((name, value) -> html.append("<div class=\"").append(name).append("\">")
                .append(value).append("</div>"));
        html.append("</div><div class=\"values resources\"></div>");
    }

    private static Map<Integer, Long> values(Map<String, Integer> mappings) {
        Map<Integer, Long> values = new LinkedHashMap<>();
        mappings.values().forEach(id -> values.put(id, id * 10L));
        return values;
    }

    private static void addExpectedValues(Map<String, Long> expected, Map<String, Integer> mappings) {
        mappings.forEach((field, id) -> expected.put(field, id * 10L));
    }

    private static void assertEntityValues(ColonyEntity colony, Map<String, Long> expected) throws Exception {
        for (Map.Entry<String, Long> entry : expected.entrySet()) {
            Field field = PlanetEntity.class.getField(entry.getKey());
            assertThat((Long) field.get(colony))
                    .as("colony field %s", entry.getKey())
                    .isEqualTo(entry.getValue());
        }
    }

    private static Map<String, Integer> mappings(String... mappings) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String mapping : mappings) {
            String[] parts = mapping.split("=");
            result.put(parts[0], Integer.parseInt(parts[1]));
        }
        return Map.copyOf(result);
    }
}
