package org.enoch.common.expression;

import java.util.List;

public record CacheEntriesResponse(String instanceId, List<CacheEntry> entries) {
}
