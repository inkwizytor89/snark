package org.enoch.conductor.api;

import org.enoch.common.config.ConfigEntry;
import org.enoch.common.config.ManagedThread;
import org.enoch.conductor.config.InstanceConfigService;
import org.enoch.conductor.config.InstanceThreadConfigurationService;
import org.enoch.conductor.instance.InstanceProfile;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.process.ProcessService;
import org.enoch.conductor.settings.ConductorSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InstanceConfigImportControllerTest {

    @TempDir
    Path directory;

    private ProfileRepository profileRepository;
    private InstanceConfigService instanceConfigService;
    private InstanceThreadConfigurationService instanceThreadConfigurationService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        org.mockito.Mockito.when(settings.getInstancesDir()).thenReturn(directory.toString());
        profileRepository = new ProfileRepository(settings);
        instanceConfigService = mock(InstanceConfigService.class);
        instanceThreadConfigurationService = mock(InstanceThreadConfigurationService.class);

        InstanceProfile profile = new InstanceProfile();
        profile.setId("worker");
        profile.setProperties("server.properties");
        profileRepository.save(profile);

        InstanceController controller = new InstanceController(
                mock(ProcessService.class), profileRepository, null, instanceConfigService,
                instanceThreadConfigurationService, null, settings, null, null);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void returnsManagedThreadStateForOverviewRefresh() throws Exception {
        when(instanceThreadConfigurationService.fetchManagedThreads("worker")).thenReturn(List.of(
                new ManagedThread("module.thread", "Running task", java.util.Map.of("interval", "5m"))));

        mvc.perform(get("/api/instances/worker/managed-threads"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("module.thread"))
                .andExpect(jsonPath("$[0].description").value("Running task"))
                .andExpect(jsonPath("$[0].parameters.interval").value("5m"));
    }

    @Test
    void importsThePropertiesFileConfiguredOnTheInstanceProfileByDefault() throws Exception {
        Files.writeString(directory.resolve("worker").resolve("server.properties"),
                "multi_module.expedition.ships=explorer:5\n");

        mvc.perform(multipart("/api/instances/worker/configs/import")
                        .param("source", "configured-properties"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(1));

        verify(instanceConfigService).setConfigs(eq("worker"), eq(List.of(
                new ConfigEntry("multi_module", "expedition", "ships", "explorer:5"))));
    }

    @Test
    void importsTheSelectedFileAndSendsItsEntriesThroughExistingConfigService() throws Exception {
        MockMultipartFile selectedFile = new MockMultipartFile(
                "file", "selected.properties", "text/plain",
                "fleet.main.time=on\n".getBytes());

        mvc.perform(multipart("/api/instances/worker/configs/import").file(selectedFile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(1));

        verify(instanceConfigService).setConfigs(eq("worker"), eq(List.of(
                new ConfigEntry("fleet", "main", "time", "on"))));
    }

    @Test
    void importsNestedTemplatesFromTheInstanceDirectory() throws Exception {
        Files.writeString(directory.resolve("worker").resolve("template.properties"), "main.extra=value\n");
        MockMultipartFile selectedFile = new MockMultipartFile(
                "file", "selected.properties", "text/plain",
                "global.main.template=template.properties\n".getBytes());

        mvc.perform(multipart("/api/instances/worker/configs/import").file(selectedFile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(2));

        verify(instanceConfigService).setConfigs(eq("worker"), eq(List.of(
                new ConfigEntry("global", "main", "extra", "value"),
                new ConfigEntry("global", "main", "template", "template.properties"))));
    }

    @Test
    void rejectsUploadedTemplatesOutsideTheInstanceDirectory() throws Exception {
        Path outsideProperties = directory.resolve("outside.properties").toAbsolutePath();
        Files.writeString(outsideProperties, "main.secret=value\n");
        MockMultipartFile selectedFile = new MockMultipartFile(
                "file", "selected.properties", "text/plain",
                ("global.main.template=" + outsideProperties.toString().replace('\\', '/') + "\n").getBytes());

        mvc.perform(multipart("/api/instances/worker/configs/import").file(selectedFile))
                .andExpect(status().isBadRequest());
    }
}
