package org.enoch.snark.instance.si.module.anomaly;

import org.enoch.common.type.Ship;
import org.enoch.snark.db.entity.ConfigEntity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnomalyDefinitionTest {
    @Test
    void threadConfigurationOverridesModuleConfiguration() {
        AnomalyDefinition definition = new AnomalyDefinition();
        definition.update(List.of(entry("source", "p[1:2:3]"), entry("ships", "explorer:1")));
        definition.update(List.of(entry("ships", "explorer:2,transporterLarge:10")));

        definition.validate();

        assertThat(definition.getSource()).isEqualTo("p[1:2:3]");
        assertThat(definition.parseShips()).containsEntry(Ship.explorer, 2L)
                .containsEntry(Ship.transporterLarge, 10L);
        assertThat(definition.threadConfiguration("anomaly1", "module").getConfigs())
                .extracting("key", "value")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("source", "p[1:2:3]"),
                        org.assertj.core.groups.Tuple.tuple("ships", "explorer:2,transporterLarge:10"));
    }

    @Test
    void rejectsMissingSource() {
        AnomalyDefinition definition = new AnomalyDefinition();
        definition.update(List.of(entry("ships", "explorer:1")));
        assertThatThrownBy(definition::validate).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingOrInvalidShips() {
        for (String ships : List.of("", "all", "none", "notAShip:1", "explorer:0", "explorer:-1",
                "explorer", "explorer:abc", "explorer:1:2", "explorer:1,", ",explorer:1",
                "explorer:1,,transporterLarge:1", "explorer:1,explorer:2", "explorer:all",
                "explorer:1all", "solarSatellite:1", "explorer:9223372036854775808")) {
            AnomalyDefinition definition = new AnomalyDefinition();
            definition.update(List.of(entry("source", "p[1:2:3]"), entry("ships", ships)));
            assertThatThrownBy(definition::validate).as(ships).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void acceptsSupportedNumericAbbreviations() {
        assertThat(AnomalyDefinition.parseShips("explorer:1k,transporterLarge:1.234"))
                .containsEntry(Ship.explorer, 1000L).containsEntry(Ship.transporterLarge, 1234L);
    }

    private static ConfigEntity entry(String key, String value) {
        ConfigEntity entity = new ConfigEntity();
        entity.key = key;
        entity.value = value;
        return entity;
    }
}
