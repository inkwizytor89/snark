package org.enoch.snark.instance.si.module.update;

import lombok.Data;
import org.enoch.common.config.ConfigDefinition;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.config.ThreadConfig;

import java.util.ArrayList;
import java.util.List;

@Data
public class UpdateDefinition implements ThreadConfig {

    private String refresh;
    private String checkSpyReportsDuration;
    private String empireLoadDuration;

    public UpdateDefinition() {
        for (ConfigDefinition config : threadDefinition().getConfigs()) {
            switch (config.getKey()) {
                case UpdateThread.REFRESH -> refresh = config.getValue();
                case UpdateThread.CHECK_SPY_REPORTS_DURATION -> checkSpyReportsDuration = config.getValue();
                case UpdateThread.EMPIRE_LOAD_DURATION -> empireLoadDuration = config.getValue();
                default -> {
                }
            }
        }
    }

    public void update(List<ConfigEntity> configs) {
        for (ConfigEntity config : configs) {
            switch (config.key) {
                case UpdateThread.REFRESH -> refresh = config.value;
                case UpdateThread.CHECK_SPY_REPORTS_DURATION -> checkSpyReportsDuration = config.value;
                case UpdateThread.EMPIRE_LOAD_DURATION -> empireLoadDuration = config.value;
                default -> {
                }
            }
        }
    }

    public static ThreadDefinition threadDefinition() {
        List<ConfigDefinition> configs = new ArrayList<>();
        configs.add(new ConfigDefinition(UpdateThread.REFRESH, "12M", false,
                "How often the navigator and colony state should be refreshed."));
        configs.add(new ConfigDefinition(
                UpdateThread.CHECK_SPY_REPORTS_DURATION, "2M", false,
                "Interval between checks for new spy reports and message processing."));
        configs.add(new ConfigDefinition(
                UpdateThread.EMPIRE_LOAD_DURATION, "30M", false,
                "Interval between full planet and moon empire refreshes."));
        return new ThreadDefinition(UpdateThread.threadType, UpdateThread.threadType,
                "Refreshes navigator, colony, and message state so other threads operate on a current view of the game.",
                configs);
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        ThreadDefinition definition = threadDefinition();
        List<ConfigDefinition> configs = new ArrayList<>();
        for (ConfigDefinition config : definition.getConfigs()) {
            String value = switch (config.getKey()) {
                case UpdateThread.REFRESH -> refresh;
                case UpdateThread.CHECK_SPY_REPORTS_DURATION -> checkSpyReportsDuration;
                case UpdateThread.EMPIRE_LOAD_DURATION -> empireLoadDuration;
                default -> config.getValue();
            };
            configs.add(new ConfigDefinition(
                    config.getKey(),
                    value,
                    config.getType(),
                    config.isTemporary(),
                    config.getDescription()));
        }
        ThreadDefinition configured = new ThreadDefinition(thread, definition.getType(), definition.getDescription(), configs);
        configured.setModule(module);
        return configured;
    }
}
