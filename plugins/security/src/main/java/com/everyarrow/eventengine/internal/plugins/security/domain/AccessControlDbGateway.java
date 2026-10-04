/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.eventengine.core.security.SecurityServiceContract;
import com.everyarrow.eventengine.core.services.runtime.PostgresHelper;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public class AccessControlDbGateway {

    private static final String DEFAULT_DB = SecurityServiceContract.DATABASE;
    private static final String DEFAULT_SCHEMA = SecurityServiceContract.SCHEMA;
    private static final String DB_CONFIG = "EA_SECURITY_SERVICE_DB_NAME";
    private static final String SCHEMA_CONFIG = "EA_SECURITY_SERVICE_SCHEMA";

    private final PostgresHelper postgresHelper;
    private final String dbName;
    private final String schemaName;

    public AccessControlDbGateway() {
        this(new PostgresHelper(), Environment.getInstance());
    }

    public AccessControlDbGateway(PostgresHelper postgresHelper) {
        this(postgresHelper, Environment.getInstance());
    }

    AccessControlDbGateway(PostgresHelper postgresHelper, Environment environment) {
        this.postgresHelper = postgresHelper;
        this.dbName = resolve(environment, DB_CONFIG, DEFAULT_DB);
        this.schemaName = resolve(environment, SCHEMA_CONFIG, DEFAULT_SCHEMA);
    }

    public JsonObject process(String functionName, JsonObject params) {
        return postgresHelper.processDbFunction(dbName, schemaName, functionName, params);
    }

    public JsonObject process(String functionName, String jsonType, JsonObject params) {
        return postgresHelper.processDbFunction(dbName, schemaName, functionName, jsonType, params);
    }

    public JsonElement processElement(String functionName, JsonObject params) {
        return postgresHelper.processDbFunctionElement(dbName, schemaName, functionName, params);
    }

    private static String resolve(Environment environment, String key, String fallback) {
        String value = environment == null ? null : environment.get(key, "");
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
