package com.everyarrow.eventengine.plugins.swarm.api;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.swarm.processors.DittoeSwarmApiEventProcessor;

/**
 * Compatibility name for older references. New plugin metadata should target
 * {@link DittoeSwarmApiEventProcessor}.
 */
public class DittoeSwarmApiEventHandler extends DittoeSwarmApiEventProcessor {

    public DittoeSwarmApiEventHandler(Engine engine) {
        super(engine);
    }
}
