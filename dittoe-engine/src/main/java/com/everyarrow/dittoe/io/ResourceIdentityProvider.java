package com.everyarrow.dittoe.io;

import org.everyarrow.dittoe.schema.Resource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Connector-owned rules for building stable, qualified resource identities.
 */
public interface ResourceIdentityProvider {
    List<String> resourceIdentityPropertyKeys();

    default QualifiedResourceIdentity qualifyResource(Resource resource) {
        if (resource == null) {
            throw new IllegalArgumentException("Resource cannot be null.");
        }

        Map<String, String> identityProperties = new LinkedHashMap<>();
        Map<String, String> resourceProperties = resource.getResourceProperties();
        for (String key : resourceIdentityPropertyKeys()) {
            String value = resourceProperties == null ? null : resourceProperties.get(key);
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Resource identity property '" + key + "' cannot be blank.");
            }
            identityProperties.put(key, value);
        }

        return new QualifiedResourceIdentity(resource.getResourceName(), identityProperties);
    }
}
