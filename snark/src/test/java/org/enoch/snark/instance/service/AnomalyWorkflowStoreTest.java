package org.enoch.snark.instance.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnomalyWorkflowStoreTest {
    @Test
    void readsOldRecordsWithoutAssigningAnOwner() {
        CacheEntryRepository cache = mock(CacheEntryRepository.class);
        when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenReturn(
                "{\"phase\":\"DISCOVERED\",\"sourceCp\":12,\"ships\":\"explorer:1\","
                        + "\"missionId\":\"42\",\"galaxy\":4,\"system\":155,\"position\":15}");
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        var store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);

        assertThat(store.read().ownerId()).isNull();
    }

    @Test
    void cancelsOnlyTheMatchingUnchangedScanReservation() {
        CacheEntryRepository cache = mock(CacheEntryRepository.class);
        AtomicReference<String> stored = new AtomicReference<>();
        when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenAnswer(invocation -> stored.get());
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(1));
            return null;
        }).when(cache).setValue(eq(AnomalyWorkflowStore.CACHE_KEY), anyString());
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        AnomalyWorkflowStore store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);

        store.begin(12, "explorer:1", 1L);
        assertThatThrownBy(() -> store.cancelBeforeScan(13, "explorer:1", 1L))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.cancelBeforeScan(12, "explorer:2", 1L))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store.read().phase()).isEqualTo("SCANNING");
        assertThatThrownBy(() -> store.cancelBeforeScan(12, "explorer:1", 2L))
                .isInstanceOf(IllegalStateException.class);
        store.cancelBeforeScan(12, "explorer:1", 1L);
        assertThat(store.read()).isNull();

        store.begin(12, "explorer:1", 1L);
        store.discovered(12, "explorer:1", 1L, new AnomalyDiscovery("42", new Planet(4, 155, 15)));
        assertThatThrownBy(() -> store.cancelBeforeScan(12, "explorer:1", 1L))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store.read().phase()).isEqualTo("DISCOVERED_PENDING");
        verify(transactions, atLeastOnce()).commit(any());
    }

    @Test
    void persistsIntentAndDiscoveryAndBlocksAnotherWorkflowAfterRestart() {
        CacheEntryRepository cache = mock(CacheEntryRepository.class);
        AtomicReference<String> stored = new AtomicReference<>();
        when(cache.getValue(AnomalyWorkflowStore.CACHE_KEY)).thenAnswer(invocation -> stored.get());
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(1));
            return null;
        }).when(cache).setValue(eq(AnomalyWorkflowStore.CACHE_KEY), anyString());
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        AnomalyWorkflowStore store = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);

        store.begin(12, "explorer:1", 1L);
        assertThat(store.read().phase()).isEqualTo("SCANNING");
        var restarted = new AnomalyWorkflowStore(cache, new ObjectMapper(), transactions);
        assertThatThrownBy(() -> restarted.begin(12, "explorer:1", 1L))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("reconciliation");
        assertThatThrownBy(() -> restarted.discovered(12, "explorer:1", 2L,
                new AnomalyDiscovery("42", new Planet(4, 155, 15)))).isInstanceOf(IllegalStateException.class);
        restarted.discovered(12, "explorer:1", 1L, new AnomalyDiscovery("42", new Planet(4, 155, 15)));
        assertThat(restarted.read()).isEqualTo(new AnomalyWorkflowStore.Workflow(
                "DISCOVERED_PENDING", 12, "explorer:1", "42", 4, 155, 15, 1L));
        var pending = restarted.read();
        assertThatThrownBy(() -> restarted.markDispatching(pending)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> restarted.confirmPreparation(new AnomalyWorkflowStore.Workflow(
                "DISCOVERED_PENDING", 12, "explorer:1", "99", 4, 155, 15, 1L)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(restarted.read()).isEqualTo(pending);
        restarted.confirmPreparation(pending);
        assertThatThrownBy(() -> restarted.confirmPreparation(pending)).isInstanceOf(IllegalStateException.class);
        var discovery = restarted.read();
        assertThat(discovery.phase()).isEqualTo("READY");
        restarted.markDispatching(discovery);
        assertThat(restarted.read().phase()).isEqualTo("DISPATCHING");
        assertThatThrownBy(() -> restarted.markDispatching(discovery))
                .isInstanceOf(IllegalStateException.class);
        restarted.cancelDispatchReservation(discovery);
        assertThat(restarted.read()).isEqualTo(discovery);
        verify(transactions, atLeastOnce()).commit(any());
    }
}
