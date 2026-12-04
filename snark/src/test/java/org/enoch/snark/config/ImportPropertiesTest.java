package org.enoch.snark.config;

import org.enoch.common.config.ConfigEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImportPropertiesTest {

    @Test
    void loadsTemplatesRecursivelyInlineAndPreservesPropertyOrder(@TempDir Path tempDir) throws Exception {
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

        List<ConfigEntry> entries = new ImportProperties().loadFromFile(root.toString());

        assertEquals(List.of(
                "global.main.before=root-before",
                "multi_module.main.template=" + toPropertiesPath(moduleTemplate),
                "multi_module.main.first=module-first",
                "child.main.template=" + toPropertiesPath(childTemplate),
                "child.worker.time=on",
                "multi_module.worker.pause=10S",
                "global.main.after=root-after"
        ), entries.stream().map(ConfigEntry::toString).toList());
    }

    @Test
    void reportsTemplateCycles(@TempDir Path tempDir) throws Exception {
        Path properties = tempDir.resolve("cycle.properties");
        Files.writeString(properties, "main.template=" + toPropertiesPath(properties) + "\n");

        assertThrows(IOException.class, () -> new ImportProperties().loadFromFile(properties.toString()));
    }

    private String toPropertiesPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }
}
