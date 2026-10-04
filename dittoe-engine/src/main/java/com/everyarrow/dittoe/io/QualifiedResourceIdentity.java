package com.everyarrow.dittoe.io;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Connector-qualified identity for a discovered resource.
 *
 * <p>The resource name and identity values are deliberately kept exact. Display labels and
 * auto-matching hints are separate presentation concerns.</p>
 *
 * @param resourceName exact connector resource name
 * @param identityProperties connector-owned identity properties in declared order
 */
public record QualifiedResourceIdentity(String resourceName, Map<String, String> identityProperties) {
    public QualifiedResourceIdentity {
        if (resourceName == null || resourceName.isBlank()) {
            throw new IllegalArgumentException("Resource name cannot be blank.");
        }
        identityProperties = identityProperties == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(identityProperties));
    }
}
