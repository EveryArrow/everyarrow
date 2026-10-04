package com.everyarrow.eventengine.plugins.swarm.api;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.swarm.processors.DittoeSwarmApiQueryProcessor;

/**
 * Compatibility name for older references. New plugin metadata should target
 * {@link DittoeSwarmApiQueryProcessor}.
 */
public class DittoeSwarmApiQueryHandler extends DittoeSwarmApiQueryProcessor {

    public DittoeSwarmApiQueryHandler(Engine engine) {
        super(engine);
    }
}
