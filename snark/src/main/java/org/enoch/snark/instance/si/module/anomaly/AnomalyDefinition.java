package org.enoch.snark.instance.si.module.anomaly;

import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.config.ThreadConfig;

import java.util.List;

public class AnomalyDefinition implements ThreadConfig {

    public static final String THREAD_TYPE = "anomaly";
    private static final String DESCRIPTION = "Placeholder thread for anomaly-related behavior.";

    public static ThreadDefinition threadDefinition() {
        return new ThreadDefinition(THREAD_TYPE, THREAD_TYPE, DESCRIPTION, List.of());
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        ThreadDefinition definition = threadDefinition();
        ThreadDefinition configured = new ThreadDefinition(
                thread, definition.getType(), definition.getDescription(), definition.getConfigs());
        configured.setModule(module);
        return configured;
    }
}
