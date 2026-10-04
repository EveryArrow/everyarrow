/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.perch.domain;

import com.everyarrow.eventengine.core.perch.PerchServiceContract;

import java.util.Set;
import java.util.stream.Collectors;

public final class PerchRegistryContract {
    public static final Set<String> LIFECYCLE_FUNCTIONS = Set.of(
            "get_group_by_name",
            "create_group",
            "update_group",
            "start_group",
            "end_group",
            "get_job_by_name",
            "create_job",
            "update_job",
            "start_job",
            "end_job",
            "get_task_by_name",
            "create_task",
            "start_task",
            "end_task",
            "get_instrument_executions",
            "get_instrument_executions_by_parent_id");

    public static final Set<String> LIFECYCLE_SERVICE_TYPES = LIFECYCLE_FUNCTIONS.stream()
            .map(PerchRegistryContract::telemetryService)
            .collect(Collectors.toUnmodifiableSet());

    public static final String HEALTH_SERVICE_TYPE = telemetryService("get_environments");

    private PerchRegistryContract() {
    }

    private static String telemetryService(String functionName) {
        return PerchServiceContract.service(functionName);
    }
}
