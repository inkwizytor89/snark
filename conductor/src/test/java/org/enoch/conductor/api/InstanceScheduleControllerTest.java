package org.enoch.conductor.api;

import org.enoch.conductor.instance.InstanceProfile;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.process.ProcessService;
import org.enoch.conductor.settings.ConductorSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InstanceScheduleControllerTest {
    @TempDir
    Path directory;
    ProfileRepository repository;
    ProcessService processes;
    MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        ConductorSettings settings = mock(ConductorSettings.class);
        when(settings.getInstancesDir()).thenReturn(directory.toString());
        repository = new ProfileRepository(settings);
        processes = mock(ProcessService.class);
        InstanceProfile profile = new InstanceProfile();
        profile.setId("worker");
        repository.save(profile);
        InstanceController controller = new InstanceController(processes, repository, null, null,
                null, null, settings, null, null);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void persistsAndAppliesEachAutoStartModeIncludingRetainedPlan() throws Exception {
        mvc.perform(get("/api/instances"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]['auto-start']").value("off"));
        for (String value : new String[] {"on", "09:20?8M-09:39;10:20-10:39",
                "off09:20?8M-09:39;10:20-10:39", "on09:20?8M-09:39;10:20-10:39", "off"}) {
            mvc.perform(put("/api/instances/worker/auto-start").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"auto-start\":\"" + value + "\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$['auto-start']").value(value));
            assertEquals(value, repository.findById("worker").orElseThrow().getAutoStart());
        }
        verify(processes, times(5)).applyAutomaticSchedules();
        assertFalse(Files.readString(directory.resolve("worker").resolve("config.json")).contains("autoStart"));
        assertFalse(Files.readString(directory.resolve("worker").resolve("config.json")).contains("\"time\""));
    }

    @Test
    void rejectsInvalidSchedulesWithoutChangingTheProfile() throws Exception {
        for (String value : new String[] {"", "garbage", "oninvalid", "25:00-12:00",
                "09:00-10:00;", "09:00?-10:00"}) {
            mvc.perform(put("/api/instances/worker/auto-start").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"auto-start\":\"" + value + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        assertEquals("off", repository.findById("worker").orElseThrow().getAutoStart());
        verify(processes, times(0)).applyAutomaticSchedules();
        mvc.perform(put("/api/instances/unknown/auto-start").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"auto-start\":\"on\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void manualStartAndStopDoNotChangeTheSchedule() throws Exception {
        InstanceProfile profile = repository.findById("worker").orElseThrow();
        profile.setAutoStart("on");
        repository.save(profile);

        mvc.perform(post("/api/instances/worker/start")).andExpect(status().isOk());
        mvc.perform(post("/api/instances/worker/stop")).andExpect(status().isOk());

        assertEquals("on", repository.findById("worker").orElseThrow().getAutoStart());
        verify(processes).start(profile);
        verify(processes).stop("worker");
    }
}
