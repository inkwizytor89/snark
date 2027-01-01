package org.enoch.snark.instance.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

@Component
public class AnomalyWorkflowStore {
    public static final String CACHE_KEY = "anomaly_workflow";
    private final CacheEntryRepository cache;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;

    public AnomalyWorkflowStore(CacheEntryRepository cache, ObjectMapper mapper,
                                PlatformTransactionManager transactionManager) {
        this.cache = cache;
        this.mapper = mapper;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public synchronized void begin(int sourceCp, String ships, long ownerId) {
        Objects.requireNonNull(ships, "ships");
        if (ownerId <= 0) throw new IllegalArgumentException("Anomaly workflow owner must have a persisted ID");
        transaction.executeWithoutResult(status -> {
            String existing = cache.getValue(CACHE_KEY);
            if (existing != null && !existing.isBlank()) {
                throw new IllegalStateException("Anomaly workflow requires reconciliation: " + existing);
            }
            cache.setValue(CACHE_KEY, json(new Workflow("SCANNING", sourceCp, ships, null, null, null, null, ownerId)));
        });
    }

    public synchronized void discovered(int sourceCp, String ships, long ownerId, AnomalyDiscovery discovery) {
        transaction.executeWithoutResult(status -> {
            Workflow previous = readValue(cache.getValue(CACHE_KEY));
            if (previous == null || !"SCANNING".equals(previous.phase())
                    || previous.sourceCp() != sourceCp || !previous.ships().equals(ships)
                    || !Objects.equals(previous.ownerId(), ownerId)) {
                throw new IllegalStateException("Anomaly workflow changed while scanning");
            }
            var target = discovery.target();
            cache.setValue(CACHE_KEY, json(new Workflow("DISCOVERED_PENDING", sourceCp, ships, discovery.missionId(),
                    target.galaxy, target.system, target.position, ownerId)));
        });
    }

    public synchronized void cancelBeforeScan(int sourceCp, String ships, long ownerId) {
        Workflow expected = new Workflow("SCANNING", sourceCp, ships, null, null, null, null, ownerId);
        transaction.executeWithoutResult(status -> {
            Workflow current = readValue(cache.getValue(CACHE_KEY));
            if (!expected.equals(current)) {
                throw new IllegalStateException("Anomaly workflow changed before scan cancellation");
            }
            cache.setValue(CACHE_KEY, "");
        });
    }

    public synchronized Workflow read() {
        return transaction.execute(status -> readValue(cache.getValue(CACHE_KEY)));
    }

    public synchronized void confirmPreparation(Workflow expected) {
        transition(expected, "DISCOVERED_PENDING", "READY");
    }

    public synchronized void markDispatching(Workflow expected) {
        transition(expected, "READY", "DISPATCHING");
    }

    public synchronized void cancelDispatchReservation(Workflow expected) {
        transition(withPhase(expected, "DISPATCHING"), "DISPATCHING", "READY");
    }

    private void transition(Workflow expected, String requiredPhase, String nextPhase) {
        Objects.requireNonNull(expected, "expected");
        transaction.executeWithoutResult(status -> {
            Workflow current = readValue(cache.getValue(CACHE_KEY));
            if (!requiredPhase.equals(expected.phase()) || !expected.equals(current)) {
                throw new IllegalStateException("Anomaly workflow changed before transition to " + nextPhase);
            }
            cache.setValue(CACHE_KEY, json(withPhase(current, nextPhase)));
        });
    }

    private Workflow withPhase(Workflow workflow, String phase) {
        return new Workflow(phase, workflow.sourceCp(), workflow.ships(), workflow.missionId(),
                workflow.galaxy(), workflow.system(), workflow.position(), workflow.ownerId());
    }

    private Workflow readValue(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return mapper.readValue(value, Workflow.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid persisted anomaly workflow", exception);
        }
    }

    private String json(Workflow workflow) {
        try {
            return mapper.writeValueAsString(workflow);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize anomaly workflow", exception);
        }
    }

    public record Workflow(String phase, int sourceCp, String ships, String missionId,
                           Integer galaxy, Integer system, Integer position, Long ownerId) {
    }
}
