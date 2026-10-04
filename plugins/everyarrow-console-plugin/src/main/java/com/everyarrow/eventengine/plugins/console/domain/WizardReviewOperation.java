package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonObject;
import java.util.UUID;
import org.slf4j.LoggerFactory;

/** Asynchronous safe review projection; never persists PMDs or starts execution. */
public final class WizardReviewOperation {
    private final WizardOperationRepository operations = new WizardOperationRepository();

    public JsonObject begin(JsonObject params) throws Exception {
        String customer = params.get("customer_id").getAsString();
        String request = UUID.fromString(params.get("operation_request_id").getAsString()).toString();
        JsonObject draft = params.getAsJsonObject("wizard_draft").deepCopy();
        int count = draft.getAsJsonArray("pipelines").size();
        if (count < 1 || count > 1000) throw new IllegalArgumentException("Expected 1 to 1000 pipelines");
        if (operations.begin(customer, request, "REVIEW", draft, count + 1)) {
            try {
                WizardOperationExecutor.execute(() -> prepare(customer, request, draft));
            } catch (RuntimeException rejected) {
                operations.finish(customer, request, WizardOperationRepository.completion(request, false, null));
                throw rejected;
            }
        }
        JsonObject response = new JsonObject();
        response.addProperty("requestId", request);
        return response;
    }

    private void prepare(String customer, String request, JsonObject draft) {
        try {
            JsonObject preview = new WizardDraftPreparationService().prepare(draft, customer, count -> {
                try {
                    operations.progress(customer, request, count);
                } catch (Exception error) {
                    throw new IllegalStateException("Unable to record review progress", error);
                }
            }).review();
            JsonObject result = WizardOperationRepository.completion(request, true, null);
            result.addProperty("message", "Review ready — not saved or running");
            result.add("preview", preview);
            operations.finish(customer, request, result);
        } catch (Exception failure) {
            LoggerFactory.getLogger(WizardReviewOperation.class).error("Review failed for {}", request, failure);
            try {
                operations.finish(customer, request, WizardOperationRepository.completion(request, false, null));
            } catch (Exception unavailable) {
                LoggerFactory.getLogger(WizardReviewOperation.class).error("Review receipt unavailable for {}", request, unavailable);
            }
        }
    }
}
