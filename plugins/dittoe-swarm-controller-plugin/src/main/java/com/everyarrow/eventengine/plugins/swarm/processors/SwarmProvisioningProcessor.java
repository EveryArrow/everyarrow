package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.swarm.domain.SwarmProvisioningWorkflow;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Annotated entrypoint for provisioning a pipeline group.
 *
 * <p>Runtime concerns live here; the launch workflow lives in
 * {@link SwarmProvisioningWorkflow}.
 */
public class SwarmProvisioningProcessor extends BaseProcessor {

    private final SwarmProvisioningWorkflow workflow;

    public SwarmProvisioningProcessor(Engine engine) {
        super(engine);
        this.workflow = new SwarmProvisioningWorkflow(engine);
    }

    @Override
    @ServiceCallName(value = "swarm.provision.launch_group", usagePurpose = com.everyarrow.eventengine.spi.model.UsagePurpose.DELEGATED_EXECUTION)
    public JsonObject execute(ServiceCall call) throws Exception {
        JsonElement result = workflow.launchGroup(call);
        return result != null && result.isJsonObject() ? result.getAsJsonObject() : new JsonObject();
    }
}
