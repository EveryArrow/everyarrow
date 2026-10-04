package com.everyarrow.eventengine.plugins.swarm.processors;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.EventManagerServiceIdentity;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.annotations.CalendarJob;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.BooleanSupplier;

/**
 * Cron-driven handler that evaluates which pipeline groups are due for
 * execution and kicks them off.
 *
 * <p>The engine's {@code SchedulerAdapter} discovers the {@link CalendarJob}
 * annotation and schedules this method via Quartz.  When the cron fires,
 * the engine calls {@code execute()} which:
 * <ol>
 *   <li>Queries {@code dittoe_swarm.pipeline.get_pipeline_metadata_groups_schedules} for all
 *       groups with an active schedule.</li>
 *   <li>For each group whose next execution time has passed, dispatches
 *       a {@code swarm.command.dispatch} with {@code action=execute_group}
 *       through the engine.</li>
 * </ol>
 *
 * <p>The cron expression defaults to every minute.  If pipeline schedules
 * are stored with finer granularity (they aren't currently), bump the
 * frequency.
 */
public class SwarmScheduleProcessor implements ServiceCallHandler {

    private static final Logger log = LoggerFactory.getLogger(SwarmScheduleProcessor.class);

    private final Engine engine;
    private final BooleanSupplier serviceIdentityConfigured;

    public SwarmScheduleProcessor(Engine engine) {
        this(engine, () -> new EventManagerServiceIdentity().isConfigured());
    }

    public SwarmScheduleProcessor(Engine engine, BooleanSupplier serviceIdentityConfigured) {
        this.engine = engine;
        this.serviceIdentityConfigured = serviceIdentityConfigured;
    }

    @ServiceCallName(value = "swarm.schedule.evaluate", usagePurpose = com.everyarrow.eventengine.spi.model.UsagePurpose.DELEGATED_EXECUTION)
    @CalendarJob(cron = "0 * * * * ?", timezone = "UTC", id = "swarm-schedule-evaluator")
    public JsonObject evaluate(JsonObject params, String type, String source) throws Exception {
        log.debug("[swarm-schedule] Evaluating due pipeline groups");
        EventManagerServiceIdentity serviceIdentity = new EventManagerServiceIdentity();
        if (!serviceIdentityConfigured.getAsBoolean()) {
            String message = EventManagerServiceIdentity.API_KEY_CONFIG
                    + " is required for scheduled swarm evaluation";
            log.error("[swarm-schedule] {}", message);
            return error(message);
        }

        // Fetch all active schedules
        JsonObject scheduleResult = engineExecute(
                serviceIdentity,
                "dittoe_swarm.pipeline.get_pipeline_metadata_groups_schedules",
                params != null ? params : new JsonObject());

        if (scheduleResult == null || !scheduleResult.has("data")) {
            log.debug("[swarm-schedule] No schedules returned");
            return ok("No schedules to evaluate");
        }

        JsonElement data = scheduleResult.get("data");
        if (!data.isJsonArray()) {
            log.debug("[swarm-schedule] Schedule data is not an array");
            return ok("No schedules to evaluate");
        }

        JsonArray schedules = data.getAsJsonArray();
        int dispatched = 0;

        for (JsonElement el : schedules) {
            if (!el.isJsonObject()) continue;
            JsonObject schedule = el.getAsJsonObject();

            // Each schedule contains group_id and the schedule metadata.
            // The DB function already filters to only groups that are due.
            String groupId = optString(schedule, "group_id");
            if (groupId == null) continue;

            log.info("[swarm-schedule] Dispatching group execution: {}", groupId);

            JsonObject executeParams = new JsonObject();
            executeParams.addProperty("action", "execute_group");
            executeParams.addProperty("group_id", groupId);
            if (schedule.has("customer_id")) {
                executeParams.add("customer_id", schedule.get("customer_id"));
            }
            if (!schedule.has("project_id") || schedule.get("project_id").isJsonNull()) {
                log.error("[swarm-schedule] Skipping group {} because project_id is missing", groupId);
                continue;
            }
            executeParams.add("project_id", schedule.get("project_id"));
            if (schedule.has("runner_provider") && !schedule.get("runner_provider").isJsonNull()) {
                executeParams.add("runner_provider", schedule.get("runner_provider"));
            }

            engineExecute(serviceIdentity, "swarm.command.dispatch", executeParams);
            dispatched++;
        }

        log.info("[swarm-schedule] Evaluation complete. Dispatched {} groups.", dispatched);
        return ok("Dispatched " + dispatched + " groups");
    }

    @Override
    public JsonObject execute(JsonObject params, String type, String source) throws Exception {
        return evaluate(params, type, source);
    }

    private JsonObject engineExecute(EventManagerServiceIdentity serviceIdentity, String serviceType, JsonObject params) throws Exception {
        ServiceCall call = serviceIdentity.newServiceCall(engine);
        call.setType(serviceType);
        call.setParams(params);
        ServiceCallResponse response = engine.execute(call);
        return response.getBody() != null ? response.getBody().getAsJsonObject() : new JsonObject();
    }

    private static String optString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return null;
        return obj.get(key).getAsString();
    }

    private static JsonObject ok(String message) {
        JsonObject result = new JsonObject();
        result.addProperty("success", true);
        result.addProperty("message", message);
        return result;
    }

    private static JsonObject error(String message) {
        JsonObject result = new JsonObject();
        result.addProperty("success", false);
        result.addProperty("error", message);
        return result;
    }
}
