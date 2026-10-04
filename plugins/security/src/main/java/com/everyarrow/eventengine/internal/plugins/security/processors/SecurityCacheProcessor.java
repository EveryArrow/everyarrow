/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.security.SecurityDecisionCache;
import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.annotations.PostgresNotification;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public class SecurityCacheProcessor extends BaseProcessor {

    @ServiceCallName(value = SecurityServiceContract.CACHE_INVALIDATE,
            applicationKey = SecurityServiceContract.APPLICATION_KEY,
            open = true)
    @PostgresNotification(database = SecurityServiceContract.DATABASE,
            channel = SecurityServiceContract.CACHE_INVALIDATION_CHANNEL,
            applicationKey = SecurityServiceContract.APPLICATION_KEY,
            open = true)
    public JsonElement invalidate(ServiceCall call) {
        Engine engine = call == null ? null : call.getEngine();
        SecurityDecisionCache cache = engine == null ? null : engine.getSecurityDecisionCache();
        if (cache != null) {
            cache.clear();
        }

        JsonObject result = new JsonObject();
        result.addProperty("invalidated", cache != null);
        result.addProperty("channel", SecurityServiceContract.CACHE_INVALIDATION_CHANNEL);
        return result;
    }
}
