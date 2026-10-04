package com.everyarrow.eventengine.plugins.console.actions;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.model.PerchHelper;

public abstract class BaseAction<TRequest, TResult> {

    public final TResult execute(TRequest request) throws Exception {
        return execute(null, request);
    }

    public abstract TResult execute(ServiceCall call, TRequest request) throws Exception;

    protected PerchHelper perchHelper() {
        return new PerchHelper();
    }
}
