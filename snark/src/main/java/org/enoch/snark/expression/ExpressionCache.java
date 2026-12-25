package org.enoch.snark.expression;

import org.enoch.common.expression.ExpressionCacheEntry;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class ExpressionCache {

    public static final Duration CACHE_TTL = Duration.ofSeconds(50);

    private final Map<String, List<CacheEntry<?>>> entriesByKey = new HashMap<>();

    static final class CacheEntry<T> {
        final T value;
        final Instant expiresAt;
        final List<String> keys;

        CacheEntry(T value, Instant expiresAt, List<String> keys) {
            this.value = value;
            this.expiresAt = expiresAt;
            this.keys = keys;
        }

        boolean isValid() {
            return Instant.now().isBefore(expiresAt);
        }
    }

    public synchronized boolean containsValid(String key) {
        return findValidEntry(key) != null;
    }

    synchronized CacheEntry<?> get(String key) {
        return findValidEntry(key);
    }

    public synchronized void put(String key, Object value, String... invalidationKeys) {
        removeEntriesForKey(key);

        Set<String> keys = new LinkedHashSet<>();
        keys.add(key);
        for (String invalidationKey : invalidationKeys) {
            if (invalidationKey != null && !invalidationKey.isBlank()) {
                keys.add(invalidationKey);
            }
        }

        CacheEntry<?> entry = new CacheEntry<>(value, Instant.now().plus(CACHE_TTL), List.copyOf(keys));
        for (String entryKey : entry.keys) {
            entriesByKey.computeIfAbsent(entryKey, ignored -> new ArrayList<>()).add(entry);
        }
    }

    public synchronized int invalidateByKey(String key) {
        return removeEntriesForKey(key);
    }

    public synchronized int clearAll() {
        int size = getSize();
        entriesByKey.clear();
        return size;
    }

    public synchronized int getSize() {
        Set<CacheEntry<?>> entries = new HashSet<>();
        entriesByKey.values().forEach(entries::addAll);
        return entries.size();
    }

    public synchronized List<ExpressionCacheEntry> snapshot() {
        Set<CacheEntry<?>> uniqueEntries = new HashSet<>();
        entriesByKey.values().forEach(uniqueEntries::addAll);
        Instant now = Instant.now();
        return uniqueEntries.stream()
                .filter(entry -> now.isBefore(entry.expiresAt))
                .map(entry -> new ExpressionCacheEntry(entry.keys, String.valueOf(entry.value), entry.expiresAt))
                .sorted(java.util.Comparator.comparing(entry -> entry.keys().getFirst()))
                .toList();
    }

    private CacheEntry<?> findValidEntry(String key) {
        List<CacheEntry<?>> entries = entriesByKey.get(key);
        if (entries == null) {
            return null;
        }

        CacheEntry<?> validEntry = null;
        for (CacheEntry<?> entry : List.copyOf(entries)) {
            if (entry.isValid()) {
                if (validEntry == null) {
                    validEntry = entry;
                }
            } else {
                removeEntry(entry);
            }
        }
        return validEntry;
    }

    private int removeEntriesForKey(String key) {
        List<CacheEntry<?>> entries = entriesByKey.get(key);
        if (entries == null) {
            return 0;
        }

        Set<CacheEntry<?>> uniqueEntries = new HashSet<>(entries);
        uniqueEntries.forEach(this::removeEntry);
        return uniqueEntries.size();
    }

    private void removeEntry(CacheEntry<?> entry) {
        for (String key : entry.keys) {
            List<CacheEntry<?>> entries = entriesByKey.get(key);
            if (entries != null) {
                entries.remove(entry);
                if (entries.isEmpty()) {
                    entriesByKey.remove(key);
                }
            }
        }
    }
}
