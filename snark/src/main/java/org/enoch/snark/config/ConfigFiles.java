package org.enoch.snark.config;

import org.enoch.common.config.ConfigEntry;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import lombok.extern.slf4j.Slf4j;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.enoch.common.config.ConfigDefinition.COMMAND_LIMIT;
import static org.enoch.common.config.ConfigDefinition.CONDITIONS;
import static org.enoch.common.config.ConfigDefinition.PAUSE;
import static org.enoch.common.config.ConfigDefinition.TIME;
import static org.enoch.common.config.ConfigDefinition.TYPE;

@Slf4j
public final class ConfigFiles {

    private static final String GLOBAL_MODULE = "global";
    private static final String TEMPLATE = "template";

    private ConfigFiles() {
    }

    public static List<ConfigEntry> loadFromFile(String propertiesPath) throws IOException {
        if (propertiesPath == null || propertiesPath.isBlank()) {
            throw new IllegalArgumentException("Properties file path is required");
        }

        List<ConfigEntry> entries = new ArrayList<>();
        loadFile(Path.of(propertiesPath), GLOBAL_MODULE, new LinkedHashSet<>(), entries);
        return entries;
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

    private static void loadFile(
            Path filePath,
            String defaultModule,
            Set<Path> activeFiles,
            List<ConfigEntry> entries
    ) throws IOException {
        Path normalizedPath = filePath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedPath)) {
            throw new IOException("Properties file does not exist: " + normalizedPath);
        }
        if (!activeFiles.add(normalizedPath)) {
            throw new IOException("Template cycle detected at: " + normalizedPath);
        }

        try {
            OrderedProperties properties = new OrderedProperties();
            try (FileInputStream input = new FileInputStream(normalizedPath.toFile())) {
                properties.load(input);
            }

            for (String property : properties.orderedKeys()) {
                ConfigEntry entry = ConfigEntry.parse(
                        property, properties.getProperty(property), defaultModule);
                entries.add(entry);

                if (TEMPLATE.equals(entry.getKey())
                        && entry.getValue() != null
                        && !entry.getValue().isBlank()) {
                    List<ConfigEntry> templateEntries = new ArrayList<>();
                    loadFile(Path.of(entry.getValue()), entry.getModule(), activeFiles, templateEntries);
                    entries.addAll(0, templateEntries);
                }
            }
        } finally {
            activeFiles.remove(normalizedPath);
        }
    }

    private static final class OrderedProperties extends Properties {

        private final Set<String> orderedKeys = new LinkedHashSet<>();

        @Override
        public synchronized Object put(Object key, Object value) {
            orderedKeys.add((String) key);
            return super.put(key, value);
        }

        private List<String> orderedKeys() {
            return List.copyOf(orderedKeys);
        }
    }
}
