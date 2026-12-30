package org.enoch.snark.config;

import org.enoch.common.config.ConfigFiles;
import org.enoch.common.config.ConfigEntry;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConfigFilesTest {

    @Test
    void prependsTemplateEntriesRecursivelyAndPreservesPropertyOrder(@TempDir Path tempDir) throws Exception {
        Path root = tempDir.resolve("server.properties");
        Path moduleTemplate = tempDir.resolve("multi.properties");
        Path childTemplate = tempDir.resolve("child.properties");
        Files.writeString(root, """
                global.main.before=root-before
                multi_module.main.template=%s
                global.main.after=root-after
                """.formatted(toPropertiesPath(moduleTemplate)));
        Files.writeString(moduleTemplate, """
                main.first=module-first
                child.main.template=%s
                worker.pause=10S
                """.formatted(toPropertiesPath(childTemplate)));
        Files.writeString(childTemplate, "worker.time=on\n");

        List<ConfigEntry> entries = ConfigFiles.loadFromFile(root.toString());

        assertEquals(List.of(
                "child.worker.time=on",
                "multi_module.main.first=module-first",
                "child.main.template=" + toPropertiesPath(childTemplate),
                "multi_module.worker.pause=10S",
                "global.main.before=root-before",
                "multi_module.main.template=" + toPropertiesPath(moduleTemplate),
                "global.main.after=root-after"
        ), entries.stream().map(ConfigEntry::toString).toList());
    }

    @Test
    void reportsTemplateCycles(@TempDir Path tempDir) throws Exception {
        Path properties = tempDir.resolve("cycle.properties");
        Files.writeString(properties, "main.template=" + toPropertiesPath(properties) + "\n");

        assertThrows(IOException.class, () -> ConfigFiles.loadFromFile(properties.toString()));
    }

    @Test
    void exportsModuleThreadAndCustomConfigValues(@TempDir Path tempDir) throws Exception {
        ModuleEntity module = new ModuleEntity("multi_module");
        module.time = "03:00?20M-23:59";
        module.conditions = "#active";
        ThreadEntity thread = new ThreadEntity("expedition", module, "expedition");
        thread.time = "on";
        thread.pause = "10S";
        thread.commandLimit = "5";
        thread.conditions = "#ready";
        ConfigEntity config = new ConfigEntity(thread, "ships", "explorer:1");
        Path exportFile = tempDir.resolve("nested").resolve("export.properties");

        ConfigExporter.exportConfiguration(exportFile.toString(),
                List.of(module), List.of(thread), List.of(config));

        Properties exported = new Properties();
        try (InputStream input = Files.newInputStream(exportFile)) {
            exported.load(input);
        }
        assertEquals("03:00?20M-23:59", exported.getProperty("multi_module.main.time"));
        assertEquals("#active", exported.getProperty("multi_module.main.conditions"));
        assertEquals("expedition", exported.getProperty("multi_module.expedition.type"));
        assertEquals("on", exported.getProperty("multi_module.expedition.time"));
        assertEquals("10S", exported.getProperty("multi_module.expedition.pause"));
        assertEquals("5", exported.getProperty("multi_module.expedition.command_limit"));
        assertEquals("#ready", exported.getProperty("multi_module.expedition.conditions"));
        assertEquals("explorer:1", exported.getProperty("multi_module.expedition.ships"));
    }

    private String toPropertiesPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }
}
