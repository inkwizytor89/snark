package org.enoch.common.expression;

import java.util.List;

public record ExpressionCacheResponse(String instanceId, List<ExpressionCacheEntry> entries) {
}
