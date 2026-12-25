package org.enoch.common.expression;

import java.time.LocalDateTime;

public record CacheEntry(Long id, String key, String value, LocalDateTime created, LocalDateTime updated) {
}
