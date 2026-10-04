package com.everyarrow.eventengine.plugins.foundry.actions;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;

public abstract class BaseAction<TRequest, TResult> {
    protected final Engine engine;

    protected BaseAction(Engine engine) {
        this.engine = engine;
    }

    public final TResult execute(TRequest request) throws Exception {
        return execute(null, request);
    }

    public abstract TResult execute(ServiceCall call, TRequest request) throws Exception;
}
