package org.enoch.conductor.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.enoch.conductor.instance.InstanceProfile;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.process.WorkerRestPortResolver;
import org.enoch.conductor.ws.WorkerSocketHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.net.BindException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExpressionControllerTest {
    private String id;
    private HttpServer server;
    private MockMvc mvc;
    private WorkerSocketHandler sockets;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> requestQuery = new AtomicReference<>();
    private final AtomicReference<String> requestMethod = new AtomicReference<>();
    private final AtomicReference<String> overrideResponse = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        for (int attempt = 0; attempt < 20 && server == null; attempt++) {
            id = "expression-test-" + UUID.randomUUID();
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", WorkerRestPortResolver.resolve(id)), 0);
            } catch (BindException e) {
                if (attempt == 19) throw e;
            }
        }
        ProfileRepository profiles = mock(ProfileRepository.class);
        when(profiles.findById(id)).thenReturn(Optional.of(new InstanceProfile()));
        sockets = mock(WorkerSocketHandler.class);
        when(sockets.getRegisteredSessionId(id)).thenReturn("session");
        mvc = MockMvcBuilders.standaloneSetup(
                new ExpressionController(profiles, sockets, new ObjectMapper().findAndRegisterModules())).build();
        server.createContext("/api/internal/expressions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            requestQuery.set(exchange.getRequestURI().getQuery());
            requestMethod.set(exchange.getRequestMethod());
            String json = overrideResponse.get();
            if (json == null) {
                json = exchange.getRequestURI().getPath().endsWith("/cache")
                        ? "{\"instanceId\":\"" + id + "\",\"entries\":[{\"keys\":[\"key\"],\"value\":\"value\",\"expiresAt\":\"2030-01-01T00:00:00Z\"}]}"
                        : "{\"instanceId\":\"" + id + "\",\"result\":\"value1\"}";
            }
            byte[] data = json.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(json.contains("\"error\"") ? 400 : 200, data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void proxiesCacheAndEvaluationToTheSelectedWorker() throws Exception {
        mvc.perform(get("/api/instances/{id}/expressions/cache", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entries[0].value").value("value"));
        assertTrue(requestQuery.get().equals("instanceId=" + id));
        mvc.perform(post("/api/instances/{id}/expressions/evaluate", id)
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expression\":\"#key1\",\"context\":{\"key1\":\"value1\"},\"returnType\":\"String\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("value1"));
        assertTrue(requestBody.get().contains("\"key1\":\"value1\""));
    }

    @Test
    void rejectsOfflineRemoteAndCrossOriginRequests() throws Exception {
        mvc.perform(get("/api/instances/{id}/expressions/cache", id).header("Origin", "https://evil.example"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/instances/{id}/expressions/cache", id).header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/instances/{id}/expressions/cache", id)
                        .with(request -> { request.setRemoteAddr("192.0.2.1"); return request; }))
                .andExpect(status().isForbidden());
        when(sockets.getRegisteredSessionId(id)).thenReturn(null);
        mvc.perform(get("/api/instances/{id}/expressions/cache", id))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("Instance is offline"));
    }

    @Test
    void reportsWorkerErrorsAndRejectsMismatchedInstances() throws Exception {
        overrideResponse.set("{\"error\":\"Invalid expression\"}");
        mvc.perform(post("/api/instances/{id}/expressions/evaluate", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expression\":\"bad\",\"context\":{},\"returnType\":\"String\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Invalid expression"));
        overrideResponse.set("{\"instanceId\":\"other\",\"entries\":[]}");
        mvc.perform(get("/api/instances/{id}/expressions/cache", id))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.error").value("Invalid worker cache response"));
    }

    @Test
    void proxiesCacheEntriesAndSaveConfirmation() throws Exception {
        overrideResponse.set("{\"instanceId\":\"" + id + "\",\"entries\":[{\"id\":1,\"key\":\"k\",\"value\":\"v\",\"created\":\"2026-01-01T00:00:00\",\"updated\":\"2026-01-01T00:00:00\"}]}");
        mvc.perform(get("/api/instances/{id}/expressions/cache-entries", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entries[0].key").value("k"));
        assertTrue(requestMethod.get().equals("GET"));
        overrideResponse.set("{\"instanceId\":\"" + id + "\",\"success\":true}");
        mvc.perform(put("/api/instances/{id}/expressions/cache-entries", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\",\"value\":\"new\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertTrue(requestMethod.get().equals("PUT"));
        assertTrue(requestBody.get().contains("\"value\":\"new\""));
        overrideResponse.set("{\"instanceId\":\"other\",\"success\":true}");
        mvc.perform(put("/api/instances/{id}/expressions/cache-entries", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\",\"value\":\"new\"}"))
                .andExpect(status().isBadGateway());
        overrideResponse.set("{\"instanceId\":\"" + id + "\"}");
        mvc.perform(put("/api/instances/{id}/expressions/cache-entries", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\",\"value\":\"new\"}"))
                .andExpect(status().isBadGateway());
        overrideResponse.set("{\"error\":\"Key and value are required\"}");
        mvc.perform(put("/api/instances/{id}/expressions/cache-entries", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"\",\"value\":\"new\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Key and value are required"));
    }
}
