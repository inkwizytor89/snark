package org.enoch.snark.config;

import org.enoch.common.config.ConfigEntry;
import org.enoch.snark.instance.si.module.anomaly.AnomalyDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThreadTypeTest {

    @Test
    void resolvesTypeKeyIgnoringCase() {
        ConfigEntry entry = new ConfigEntry("global", "custom", "TYPE", "ExPeDiTiOn");
        assertEquals("expedition", ThreadType.resolve(entry));
    }

    @Test
    void resolvesTypeFromThreadNameIgnoringCase() {
        ConfigEntry entry = new ConfigEntry("global", "MAIN_FLEET_SAVE", "source", "");
        assertEquals("fleet", ThreadType.resolve(entry));
    }

    @Test
    void defaultsToFleetForUnknownThreadName() {
        ConfigEntry entry = new ConfigEntry("global", "custom", "source", "");
        assertEquals("fleet", ThreadType.resolve(entry));
    }

    @Test
    void includesAnomalyAsAnAvailableThreadWithoutAdditionalConfiguration() {
        assertTrue(ThreadType.availableTypes().contains(AnomalyDefinition.THREAD_TYPE));
        assertEquals(0, AnomalyDefinition.threadDefinition().getConfigs().size());
    }
}
