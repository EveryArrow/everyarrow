package com.everyarrow.dittoe.io;

import java.util.List;
import java.util.Optional;
import org.everyarrow.dittoe.schema.Field;

/** Optional direct field lookup within the connector's configured connection scope. */
public interface QualifiedResourceFieldProvider {
    /**
     * Resolve an exact resource without enumerating its catalog. Empty means absent or
     * not eligible for field discovery. Authorization, network and provider failures
     * must propagate, never become an empty schema. Returned field order is authoritative.
     */
    Optional<List<Field>> getResourceFields(QualifiedResourceIdentity identity);
}
