package org.enoch.snark.expression;

import org.enoch.common.expression.CacheEntry;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CacheEntryService {
    private final CacheEntryRepository repository;

    public CacheEntryService(CacheEntryRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<CacheEntry> list() {
        return repository.findAll().stream()
                .map(entry -> new CacheEntry(entry.id, entry.key, entry.value, entry.created, entry.updated))
                .toList();
    }

    @Transactional
    public void put(String key, String value) {
        repository.setValue(key, value);
    }
}
