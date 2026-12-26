package org.enoch.common.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

public final class ConfigFiles {

    private static final String TEMPLATE = "template";

    private ConfigFiles() {
    }

    public static List<ConfigEntry> loadFromFile(String propertiesPath) throws IOException {
        return loadFromFile(propertiesPath, null);
    }

    public static List<ConfigEntry> loadFromFile(String propertiesPath, Path allowedTemplateRoot) throws IOException {
        if (propertiesPath == null || propertiesPath.isBlank()) {
            throw new IllegalArgumentException("Properties file path is required");
        }

        List<ConfigEntry> entries = new ArrayList<>();
        Path normalizedRoot = allowedTemplateRoot == null
                ? null : allowedTemplateRoot.toRealPath();
        loadFile(Path.of(propertiesPath), "global", new LinkedHashSet<>(), entries, normalizedRoot);
        return entries;
    }

    private static void loadFile(
            Path filePath,
            String defaultModule,
            Set<Path> activeFiles,
            List<ConfigEntry> entries,
            Path allowedTemplateRoot
    ) throws IOException {
        Path normalizedPath = filePath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedPath)) {
            throw new IOException("Properties file does not exist: " + normalizedPath);
        }
        Path realPath = normalizedPath.toRealPath();
        if (allowedTemplateRoot != null && !realPath.startsWith(allowedTemplateRoot)) {
            throw new IOException("Template file is outside the allowed directory: " + normalizedPath);
        }
        if (!activeFiles.add(realPath)) {
            throw new IOException("Template cycle detected at: " + normalizedPath);
        }

        try {
            OrderedProperties properties = new OrderedProperties();
            try (FileInputStream input = new FileInputStream(realPath.toFile())) {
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
                    Path templatePath = Path.of(entry.getValue());
                    if (allowedTemplateRoot != null && !templatePath.isAbsolute()) {
                        templatePath = normalizedPath.getParent().resolve(templatePath);
                    }
                    loadFile(templatePath, entry.getModule(), activeFiles, templateEntries, allowedTemplateRoot);
                    entries.addAll(0, templateEntries);
                }
            }
        } finally {
            activeFiles.remove(realPath);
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
