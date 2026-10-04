package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;

public class DittoeSwarmApiQueryProcessor extends AbstractDittoeSwarmApiDispatchProcessor {

    public DittoeSwarmApiQueryProcessor(Engine engine) {
        super(engine, "query");
    }
}
