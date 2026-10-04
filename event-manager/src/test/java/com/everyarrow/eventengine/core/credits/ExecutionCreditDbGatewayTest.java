package com.everyarrow.eventengine.core.credits;

import com.everyarrow.eventengine.core.services.runtime.PostgresHelper;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ExecutionCreditDbGatewayTest {
    @Test
    void allFinanceCallsUseTheConfiguredConnection() {
        List<String> functions = new ArrayList<>();
        PostgresHelper helper = new PostgresHelper() {
            @Override
            public JsonObject processDbFunction(String database, String schema, String function,
                                                String jsonType, JsonObject params) {
                assertNull(database, "Finance must use the shared DB_NAME connection");
                assertEquals("finance", schema);
                assertEquals("jsonb", jsonType);
                functions.add(function);
                JsonObject result = new JsonObject();
                result.addProperty("allowed", true);
                result.addProperty("reservationId", "00000000-0000-0000-0000-000000000101");
                result.addProperty("usageEventId", "00000000-0000-0000-0000-000000000102");
                return result;
            }
        };
        ExecutionCreditDbGateway gateway = new ExecutionCreditDbGateway(helper);
        ExecutionCreditRequest request = ExecutionCreditRequest.billable(
                ExecutionType.REST_SERVICE_CALL, "demo.call", "customer-1", "license-1", "install-1");

        CreditReservation reservation = gateway.reserve(request, 1).reservation();
        gateway.finalizeUsage(reservation,
                new ExecutionUsageFinalization(ExecutionOutcome.SUCCEEDED, 1, 0, 0, null));
        gateway.status(null);
        gateway.usageSummary(null);
        gateway.importLicense(new JsonObject());

        assertEquals(List.of("execution_credit_reserve", "execution_credit_finalize",
                "execution_credit_status", "execution_usage_summary", "execution_license_import"), functions);
    }
}
