package org.enoch.snark.expression;

import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.expression.function.sql.SqlFunctions;
import org.enoch.snark.instance.service.PlanetDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkerExpressionControllerTest {
    private ExpressionCache cache;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        cache = new ExpressionCache();
        CacheEntryRepository repository = mock(CacheEntryRepository.class);
        when(repository.findAll()).thenReturn(List.of());
        ExpressionService service = new ExpressionService(cache, repository, mock(ColonyRepository.class),
                mock(PlayerRepository.class), mock(SqlFunctions.class), mock(TargetRepository.class),
                mock(PlanetDataService.class));
        mvc = MockMvcBuilders.standaloneSetup(new WorkerExpressionController(cache, service, "worker")).build();
    }

    @Test
    void evaluatesWithContextAndReturnsUniqueCacheEntries() throws Exception {
        mvc.perform(post("/api/internal/expressions/evaluate?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expression\":\"#key1 + #key2\",\"context\":{\"key1\":\"value1\",\"key2\":\"value2\"},\"returnType\":\"String\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("value1value2"));
        mvc.perform(get("/api/internal/expressions/cache?instanceId=worker"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.instanceId").value("worker"))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].keys.length()").value(2))
                .andExpect(jsonPath("$.entries[0].value").value("value1value2"))
                .andExpect(jsonPath("$.entries[0].expiresAt").exists());
        assertEquals(1, cache.invalidateByKey("#key1 + #key2"));
        assertEquals(0, cache.snapshot().size());
    }

    @Test
    void handlesTypesNullResultsAndInvalidRequests() throws Exception {
        mvc.perform(post("/api/internal/expressions/evaluate?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expression\":\"null\",\"context\":{},\"returnType\":\"Object\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("null"));
        mvc.perform(post("/api/internal/expressions/evaluate?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expression\":\"1\",\"context\":{},\"returnType\":\"MissingType\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Unknown return type: MissingType"));
        mvc.perform(post("/api/internal/expressions/evaluate?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expression\":\"1\",\"context\":{},\"returnType\":\"String\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").exists());
        mvc.perform(get("/api/internal/expressions/cache?instanceId=other"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/internal/expressions/cache?instanceId=worker").header("Origin", "http://evil.example"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/internal/expressions/cache?instanceId=worker")
                        .with(request -> { request.setRemoteAddr("192.0.2.1"); return request; }))
                .andExpect(status().isForbidden());
    }
}
