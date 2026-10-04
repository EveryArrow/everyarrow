package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.plugins.swarm.domain.RunnerAttemptClaim;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonObject;

/** Authenticated adapter to canonical database admission; it never provisions or executes work. */
public final class RunnerAttemptClaimProcessor extends BaseProcessor {
    public RunnerAttemptClaimProcessor(Engine engine) { super(engine); }

    @Override
    @ServiceCallName(value = "swarm.runner.claim", usagePurpose = com.everyarrow.eventengine.spi.model.UsagePurpose.DELEGATED_EXECUTION)
    public JsonObject execute(ServiceCall call) throws Exception {
        if (call.getSecurityContext() == null || !call.getSecurityContext().isAuthenticated()
                || call.getSecurityContext().getCustomerId() == null) {
            throw new SecurityAccessDeniedException("Runner admission requires authenticated customer scope");
        }
        JsonObject params = RunnerAttemptClaim.parameters(call.getParams());
        if (!call.getSecurityContext().getCustomerId().equals(params.get("customer_id").getAsString())) {
            throw new SecurityAccessDeniedException("Runner admission customer scope mismatch");
        }
        // Canonical forwarding preserves credential metadata as well as scope;
        // the nested registry call must still pass the standard security hook.
        var result = call.execute("dittoe_swarm", "dittoe_swarm.pipeline.update_pipeline_status", params);
        if (result != null && result.isJsonObject()) { return result.getAsJsonObject(); }
        throw new IllegalStateException("Runner admission returned an invalid registry result");
    }
}
