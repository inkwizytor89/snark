package org.enoch.snark.config;

import org.enoch.common.config.ThreadDefinition;

import java.util.LinkedHashMap;
import java.util.Map;

public interface ThreadConfig {

    ThreadDefinition threadConfiguration(String thread, String module);

    default Map<String, String> managedParameters(String thread, String module) {
        return parametersFrom(threadConfiguration(thread, module));
    }

    static Map<String, String> parametersFrom(ThreadDefinition definition) {
        if (definition == null || definition.getConfigs() == null) {
            return Map.of();
        }

        Map<String, String> parameters = new LinkedHashMap<>();
        definition.getConfigs().forEach(config -> {
            if (config != null && config.getKey() != null && config.getValue() != null) {
                parameters.put(config.getKey(), config.getValue());
            }
        });
        return Map.copyOf(parameters);
    }
}
