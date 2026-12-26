package org.enoch.snark.config;

import org.enoch.common.config.ConfigEntry;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import lombok.extern.slf4j.Slf4j;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.enoch.common.config.ConfigDefinition.COMMAND_LIMIT;
import static org.enoch.common.config.ConfigDefinition.CONDITIONS;
import static org.enoch.common.config.ConfigDefinition.PAUSE;
import static org.enoch.common.config.ConfigDefinition.TIME;
import static org.enoch.common.config.ConfigDefinition.TYPE;

@Slf4j
public final class ConfigFiles {

    private ConfigFiles() {
    }

    public static List<ConfigEntry> loadFromFile(String propertiesPath) throws IOException {
        return org.enoch.common.config.ConfigFiles.loadFromFile(propertiesPath);
    }

    public static void exportConfiguration(
            String exportPath,
            List<ModuleEntity> modules,
            List<ThreadEntity> threads,
            List<ConfigEntity> configs
    ) throws IOException {
        String targetPath = exportPath == null || exportPath.isBlank() ? "export.properties" : exportPath.trim();
        Path target = Path.of(targetPath);
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Properties exported = new Properties();
        for (ModuleEntity module : modules) {
            String moduleName = module.name;
            exported.setProperty(moduleName + ".main.time", nullToEmpty(module.time));
            exported.setProperty(moduleName + ".main.conditions", nullToEmpty(module.conditions));
        }

        for (ThreadEntity thread : threads) {
            if (thread.module == null) {
                continue;
            }
            String prefix = thread.module.name + "." + thread.name + ".";
            exported.setProperty(prefix + TYPE, nullToEmpty(thread.type));
            exported.setProperty(prefix + TIME, nullToEmpty(thread.time));
            exported.setProperty(prefix + PAUSE, nullToEmpty(thread.pause));
            exported.setProperty(prefix + COMMAND_LIMIT, nullToEmpty(thread.commandLimit));
            exported.setProperty(prefix + CONDITIONS, nullToEmpty(thread.conditions));
        }

        for (ConfigEntity config : configs) {
            if (config.thread == null || config.thread.module == null) {
                continue;
            }
            String key = config.thread.module.name + "." + config.thread.name + "." + config.key;
            exported.setProperty(key, nullToEmpty(config.value));
        }

        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(target.toFile()), StandardCharsets.ISO_8859_1)) {
            exported.store(writer, "Exported configuration");
        }
        log.info("Exported {} configurations to file '{}'",
                exported.size(), target.toAbsolutePath());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

}
