package org.enoch.conductor.instance;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.enoch.conductor.settings.ConductorSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProfileRepositoryTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldPersistDefaultAutoStartInInstanceConfig() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        when(settings.getInstancesDir()).thenReturn(tempDir.toString());
        ProfileRepository repository = new ProfileRepository(settings);

        InstanceProfile profile = new InstanceProfile();
        profile.setId("instance-time");
        repository.save(profile);

        InstanceProfile savedProfile = new ObjectMapper().readValue(
                tempDir.resolve("instance-time").resolve("config.json").toFile(),
                InstanceProfile.class
        );
        assertEquals("off", savedProfile.getAutoStart());
        assertFalse(Files.readString(tempDir.resolve("instance-time").resolve("config.json")).contains("autoStart"));
        assertEquals("off", new ObjectMapper().readTree(
                Files.readString(tempDir.resolve("instance-time").resolve("config.json")))
                .get("auto-start").asText());
    }

    @Test
    void shouldMigrateOldScheduleNameAndRemoveLegacyFlags() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        when(settings.getInstancesDir()).thenReturn(tempDir.toString());
        ProfileRepository repository = new ProfileRepository(settings);
        Path dir = Files.createDirectories(tempDir.resolve("legacy"));
        Path config = dir.resolve("config.json");
        Files.writeString(config, """
                {"id":"legacy","autoStart":true,"autoMode":false,"time":"on"}
                """);

        assertEquals("on", repository.findById("legacy").orElseThrow().getAutoStart());
        String migrated = Files.readString(config);
        assertFalse(migrated.contains("autoStart"));
        assertFalse(migrated.contains("autoMode"));
        assertFalse(migrated.contains("\"time\""));
        assertEquals("on", new ObjectMapper().readTree(migrated).get("auto-start").asText());
    }

    @Test
    void shouldDefaultMissingOrBlankLegacyTimeToOff() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        when(settings.getInstancesDir()).thenReturn(tempDir.toString());
        ProfileRepository repository = new ProfileRepository(settings);
        Path missing = Files.createDirectories(tempDir.resolve("missing")).resolve("config.json");
        Path blank = Files.createDirectories(tempDir.resolve("blank")).resolve("config.json");
        Files.writeString(missing, "{\"id\":\"missing\",\"autoStart\":true}");
        Files.writeString(blank, "{\"id\":\"blank\",\"time\":\"\"}");

        assertEquals("off", repository.findById("missing").orElseThrow().getAutoStart());
        assertEquals("off", repository.findById("blank").orElseThrow().getAutoStart());
        assertEquals("off", new ObjectMapper().readTree(Files.readString(missing)).get("auto-start").asText());
        assertEquals("off", new ObjectMapper().readTree(Files.readString(blank)).get("auto-start").asText());
    }

    @Test
    void shouldPreferAutoStartWhenBothNewAndLegacyScheduleFieldsExist() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        when(settings.getInstancesDir()).thenReturn(tempDir.toString());
        ProfileRepository repository = new ProfileRepository(settings);
        Path config = Files.createDirectories(tempDir.resolve("both")).resolve("config.json");
        Files.writeString(config, """
                {"id":"both","time":"on","auto-start":"off09:00-17:00"}
                """);

        assertEquals("off09:00-17:00", repository.findById("both").orElseThrow().getAutoStart());
        assertEquals("off09:00-17:00", new ObjectMapper().readTree(Files.readString(config))
                .get("auto-start").asText());
        assertFalse(Files.readString(config).contains("\"time\""));
    }

    @Test
    void shouldPersistDiscordChannelIdInInstanceConfig() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        when(settings.getInstancesDir()).thenReturn(tempDir.toString());
        ProfileRepository repository = new ProfileRepository(settings);

        InstanceProfile profile = new InstanceProfile();
        profile.setId("instance-1");
        profile.setDiscordChannelId("123456789012345678");
        repository.save(profile);

        InstanceProfile savedProfile = new ObjectMapper().readValue(
                tempDir.resolve("instance-1").resolve("config.json").toFile(),
                InstanceProfile.class
        );
        assertEquals("123456789012345678", savedProfile.getDiscordChannelId());
    }
}
