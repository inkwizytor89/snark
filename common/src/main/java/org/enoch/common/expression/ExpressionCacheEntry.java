package org.enoch.common.expression;

import java.time.Instant;
import java.util.List;

public record ExpressionCacheEntry(List<String> keys, String value, Instant expiresAt) {
}
