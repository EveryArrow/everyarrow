package com.everyarrow.eventengine.plugins.swarm;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmCommandProcessor;

/**
 * Compatibility name for older references. New plugin metadata should target
 * {@link SwarmCommandProcessor}.
 */
public class SwarmCommandHandler extends SwarmCommandProcessor {

    public SwarmCommandHandler(Engine engine) {
        super(engine);
    }
}
