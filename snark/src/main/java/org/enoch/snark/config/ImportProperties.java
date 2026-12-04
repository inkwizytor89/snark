package org.enoch.snark.config;

import org.enoch.common.config.ConfigEntry;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

public class ImportProperties {

    private static final String GLOBAL_MODULE = "global";
    private static final String TEMPLATE = "template";

    public List<ConfigEntry> loadFromFile(String propertiesPath) throws IOException {
        if (propertiesPath == null || propertiesPath.isBlank()) {
            throw new IllegalArgumentException("Properties file path is required");
        }

        List<ConfigEntry> entries = new ArrayList<>();
        loadFile(Path.of(propertiesPath), GLOBAL_MODULE, new LinkedHashSet<>(), entries);
        return entries;
    }

    private void loadFile(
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
                    loadFile(Path.of(entry.getValue()), entry.getModule(), activeFiles, entries);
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
