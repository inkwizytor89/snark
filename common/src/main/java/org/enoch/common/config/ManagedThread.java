package org.enoch.common.config;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collections;

public record ManagedThread(String name, String description, Map<String, String> parameters) {
    public ManagedThread {
        parameters = parameters == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }
}
