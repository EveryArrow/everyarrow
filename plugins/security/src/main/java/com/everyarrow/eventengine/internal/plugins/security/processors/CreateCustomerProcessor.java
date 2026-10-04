/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.processors;

import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.internal.plugins.security.domain.CreateCustomerService;
import com.everyarrow.eventengine.spi.annotations.RestRoute;
import com.everyarrow.eventengine.spi.annotations.Secured;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.google.gson.JsonElement;

public class CreateCustomerProcessor extends BaseProcessor {

    private final CreateCustomerService createCustomerService;

    public CreateCustomerProcessor() {
        this(new CreateCustomerService());
    }

    public CreateCustomerProcessor(CreateCustomerService createCustomerService) {
        this.createCustomerService = createCustomerService;
    }

    @ServiceCallName(value = SecurityServiceContract.CUSTOMER_CREATE, applicationKey = SecurityServiceContract.APPLICATION_KEY)
    @Secured(roles = {"system", "admin"}, scopes = {"security:write"})
    @RestRoute(path = "/customer", method = "POST")
    public JsonElement createCustomer(ServiceCall call) {
        return createCustomerService.createCustomer(call);
    }
}
