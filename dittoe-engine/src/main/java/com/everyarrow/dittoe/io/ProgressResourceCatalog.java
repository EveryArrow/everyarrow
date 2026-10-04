package com.everyarrow.dittoe.io;

import java.util.List;
import java.util.function.Consumer;
import org.everyarrow.dittoe.schema.Resource;

/** Optional catalog capability for connectors that can report actual intermediate work. */
public interface ProgressResourceCatalog {
    List<Resource> getResources(Consumer<ResourceDiscoveryProgress> progress);
}
