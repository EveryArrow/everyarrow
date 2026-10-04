package com.everyarrow.eventengine.plugins.swarm;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmProvisioningProcessor;

/**
 * Backward-compatible handler name retained for existing plugin metadata and
 * external references. New code should use {@link SwarmProvisioningProcessor}.
 */
public class SwarmProvisioningHandler extends SwarmProvisioningProcessor {
    public SwarmProvisioningHandler(Engine engine) {
        super(engine);
    }
}
