package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.json.JsonUtils;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.*;

public class FoundryPostgresHelper extends com.everyarrow.eventengine.core.services.runtime.PostgresHelper {

    private static final String CONNECTOR_SCHEMA = "connector";

    @Override
    public void createServiceCall(ServiceCall serviceCall) {
        ServiceCall copy = logSafeCopy(serviceCall);
        super.createServiceCall(copy);
        serviceCall.setId(copy.getId());
        serviceCall.setDbId(copy.getDbId());
    }

    @Override
    public void updateServiceCall(ServiceCall serviceCall) {
        super.updateServiceCall(logSafeCopy(serviceCall));
    }

    private ServiceCall logSafeCopy(ServiceCall serviceCall) {
        if (serviceCall == null) {
            return null;
        }
        ServiceCall copy = new ServiceCall();
        copy.setId(serviceCall.getId());
        copy.setDbId(serviceCall.getDbId());
        copy.setType(serviceCall.getType());
        copy.setSource(serviceCall.getSource());
        copy.setSecurityContext(serviceCall.getSecurityContext());
        copy.getMetadata().putAll(serviceCall.getMetadata());
        copy.setParams(serviceCall.getParams() == null ? new JsonObject() : serviceCall.getParams().deepCopy());
        JsonObject params = copy.getParams();
        if (params == null) {
            return copy;
        }

        if (params.has("connection_properties") && params.get("connection_properties").isJsonObject()) {
            ServerHelper.encryptRequiredConnectionFields(params.getAsJsonObject("connection_properties"));
        }
        if (params.has("server") && params.get("server").isJsonObject()) {
            JsonObject server = params.getAsJsonObject("server");
            if (server.has("connectionDetails") && server.get("connectionDetails").isJsonObject()) {
                ServerHelper.encryptRequiredConnectionFields(server.getAsJsonObject("connectionDetails"));
            }
        }
        return copy;
    }

    public String processCustomerServer(ServiceCall serviceCall) {
        return processConnectorService(serviceCall);
    }

    public String processConnectorService(ServiceCall serviceCall) {
        return process(serviceCall, CONNECTOR_SCHEMA);
    }

    public Connection getFoundryConnection() throws SQLException {
        return getConnection();
    }
}
