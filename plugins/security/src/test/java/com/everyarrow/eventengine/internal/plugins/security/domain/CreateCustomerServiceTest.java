/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CreateCustomerServiceTest {

    private static final String AUTHENTICATED_PRINCIPAL_ID = "11111111-1111-1111-1111-111111111111";
    private static final String UNTRUSTED_PRINCIPAL_ID = "99999999-9999-9999-9999-999999999999";

    @Test
    void suppliesSignupPrincipalFromAuthenticatedContext() {
        CapturingGateway gateway = new CapturingGateway(success());
        CreateCustomerService service = new CreateCustomerService(gateway);
        ServiceCall call = authenticatedCall();
        call.getParams().addProperty("signup_principal_id", UNTRUSTED_PRINCIPAL_ID);

        service.createCustomer(call);

        assertEquals(AUTHENTICATED_PRINCIPAL_ID,
                gateway.payload.get("signup_principal_id").getAsString());
    }

    @Test
    void rejectsCreationWithoutAuthenticatedPrincipal() {
        CreateCustomerService service = new CreateCustomerService(new CapturingGateway(success()));
        ServiceCall call = new ServiceCall();
        call.setParams(new JsonObject());

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> service.createCustomer(call));

        assertEquals("customer_create requires an authenticated principal", error.getMessage());
    }

    @Test
    void includesDatabaseFailureDetail() {
        JsonObject failure = new JsonObject();
        failure.addProperty("status", "error");
        failure.addProperty("message", "Billing Manager template is unavailable");
        CreateCustomerService service = new CreateCustomerService(new CapturingGateway(failure));

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> service.createCustomer(authenticatedCall()));

        assertEquals(
                "customer_create failed: Billing Manager template is unavailable",
                error.getMessage());
    }

    private ServiceCall authenticatedCall() {
        ServiceCall call = new ServiceCall();
        JsonObject params = new JsonObject();
        params.addProperty("client_id", "22222222-2222-2222-2222-222222222222");
        call.setParams(params);

        SecurityContext context = new SecurityContext();
        context.setPrincipalId(AUTHENTICATED_PRINCIPAL_ID);
        call.setSecurityContext(context);
        return call;
    }

    private static JsonObject success() {
        JsonObject result = new JsonObject();
        result.addProperty("status", "success");
        return result;
    }

    private static final class CapturingGateway extends SecurityDbGateway {
        private final JsonObject result;
        private JsonObject payload;

        private CapturingGateway(JsonObject result) {
            super(null);
            this.result = result;
        }

        @Override
        public JsonObject process(String functionName, JsonObject params) {
            assertEquals("customer_create", functionName);
            payload = params.deepCopy();
            return result.deepCopy();
        }
    }
}
