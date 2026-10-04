/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.processors;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public abstract class BaseProcessor implements ServiceCallHandler {

    @Override
    public JsonElement execute(JsonObject params, String type, String source) {
        JsonObject error = new JsonObject();
        error.addProperty("error", "Direct execute() is not supported; use a named security service type.");
        return error;
    }

    @Override
    public JsonObject onError(ServiceCall call, Exception ex) {
        JsonObject error = new JsonObject();
        error.addProperty("error", "Internal server error");
        return error;
    }
}
