package com.everyarrow.dittoe.io;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exact user intent for a connector-supported new target resource. */
public record TargetResourceDefinition(String resourceName, Map<String, String> resourceProperties) {
    public TargetResourceDefinition {
        resourceProperties = resourceProperties == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(resourceProperties));
    }
}
