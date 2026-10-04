package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;

public class DittoeSwarmApiEventProcessor extends AbstractDittoeSwarmApiDispatchProcessor {

    public DittoeSwarmApiEventProcessor(Engine engine) {
        super(engine, "event");
    }
}
