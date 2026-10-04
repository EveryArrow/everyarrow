package com.everyarrow.eventengine.plugins.swarm;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.plugins.swarm.processors.SwarmScheduleProcessor;

/**
 * Compatibility name for older references. New plugin metadata should target
 * {@link SwarmScheduleProcessor}.
 */
public class SwarmScheduleExecutor extends SwarmScheduleProcessor {

    public SwarmScheduleExecutor(Engine engine) {
        super(engine);
    }
}
