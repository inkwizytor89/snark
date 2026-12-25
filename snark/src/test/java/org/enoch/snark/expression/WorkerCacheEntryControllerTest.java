package org.enoch.snark.expression;

import org.enoch.common.expression.CacheEntry;
import org.enoch.snark.db.entity.CacheEntryEntity;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkerCacheEntryControllerTest {
    private CacheEntryRepository repository;
    private ExpressionCache cache;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository = mock(CacheEntryRepository.class, CALLS_REAL_METHODS);
        cache = new ExpressionCache();
        mvc = MockMvcBuilders.standaloneSetup(
                new WorkerCacheEntryController(new CacheEntryService(repository), cache, "worker")).build();
    }

    @Test
    void listsAllDatabaseFieldsIncludingNullValues() throws Exception {
        CacheEntryEntity entity = new CacheEntryEntity();
        entity.id = 42L;
        entity.key = "key";
        entity.value = null;
        entity.created = LocalDateTime.of(2026, 1, 2, 3, 4);
        entity.updated = LocalDateTime.of(2026, 1, 3, 3, 4);
        when(repository.findAll()).thenReturn(List.of(entity));
        CacheEntry entry = new CacheEntryService(repository).list().getFirst();
        assertNull(entry.value());
        mvc.perform(get("/api/internal/expressions/cache-entries?instanceId=worker"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.instanceId").value("worker"))
                .andExpect(jsonPath("$.entries[0].id").value(42))
                .andExpect(jsonPath("$.entries[0].key").value("key"))
                .andExpect(jsonPath("$.entries[0].created").exists())
                .andExpect(jsonPath("$.entries[0].updated").exists());
    }

    @Test
    void createsAndUpdatesEntriesAndInvalidatesExpressionCache() throws Exception {
        CacheEntryEntity existing = new CacheEntryEntity();
        existing.key = "old";
        existing.value = "previous";
        LocalDateTime created = existing.created;
        when(repository.findByKey("old")).thenReturn(Optional.of(existing));
        when(repository.findByKey("new")).thenReturn(Optional.empty());
        when(repository.save(any(CacheEntryEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        cache.put("cached", "stale");
        mvc.perform(put("/api/internal/expressions/cache-entries?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"old\",\"value\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertEquals("", existing.value);
        assertEquals(created, existing.created);
        assertEquals(0, cache.getSize());
        mvc.perform(put("/api/internal/expressions/cache-entries?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"new\",\"value\":\"value\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(repository).setValue("new", "value");
    }

    @Test
    void rejectsInvalidInputAndUnauthorizedRequests() throws Exception {
        mvc.perform(put("/api/internal/expressions/cache-entries?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\" \",\"value\":\"v\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/internal/expressions/cache-entries?instanceId=worker")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"k\",\"value\":null}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/internal/expressions/cache-entries?instanceId=other"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/internal/expressions/cache-entries?instanceId=worker")
                        .header("Origin", "http://evil.example"))
                .andExpect(status().isForbidden());
        verify(repository, never()).setValue(any(), any());
    }
}
