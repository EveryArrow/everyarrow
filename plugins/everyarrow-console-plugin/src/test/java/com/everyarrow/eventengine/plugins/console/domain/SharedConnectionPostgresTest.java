package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.plugins.console.EveryArrowConsolePlugin;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.security.CryptoUtils;
import com.google.gson.JsonObject;
import java.net.URI;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SharedConnectionPostgresTest {
    @Test void sharedDiscoveryAndCredentialRotationRemainCustomerScoped() throws Exception {
        String jdbc = System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(jdbc != null && !jdbc.isBlank(), "Requires disposable PostgreSQL");
        String user = System.getenv("FOUNDRY_TEST_DB_USER"), password = System.getenv("FOUNDRY_TEST_DB_PASSWORD");
        String database = "shared_connections_" + UUID.randomUUID().toString().replace("-", "");
        Map<String,String> previous = new LinkedHashMap<>();
        var engineField = EveryArrowConsolePlugin.class.getDeclaredField("engine");
        engineField.setAccessible(true);
        Object previousEngine = engineField.get(null);
        try (var admin = DriverManager.getConnection(jdbc,user,password); var adminSql=admin.createStatement()) {
            adminSql.execute("CREATE DATABASE " + database);
            try {
                URI address = URI.create(jdbc.substring(5));
                Map<String,String> configuration = Map.of("DB_HOST",address.getHost(),"DB_PORT",Integer.toString(address.getPort()),
                        "DB_NAME",database,"DB_USERNAME",user,"DB_PASSWORD",password,"DB_SSL_MODE","disable",
                        "SECRET_KEY",CryptoUtils.generateKey());
                configuration.forEach((key,value)->{previous.put(key,Environment.getInstance().get(key,""));Environment.put(key,value);});
                // Only protected-field registry lookup is stubbed. Connection lookup and writes use PostgreSQL.
                engineField.set(null, new Engine() {
                    @Override public ServiceCallResponse execute(ServiceCall call) {
                        assertTrue(call.getType().endsWith("get_protected_fields"));
                        return ServiceCallResponse.ok(call.getType(),new JsonObject(),0);
                    }
                });
                try (var connection = DriverManager.getConnection(jdbc.substring(0,jdbc.lastIndexOf('/')+1)+database,user,password);
                     var sql = connection.createStatement()) {
                    sql.execute("""
                        CREATE SCHEMA connector; CREATE SCHEMA event_manager;
                        CREATE TABLE connector.supported_servers(id integer PRIMARY KEY,type text,name text);
                        CREATE TABLE connector.customer_server(id integer PRIMARY KEY,customer_id uuid,supported_server_id integer,name text,connection_properties jsonb);
                        CREATE TABLE event_manager.project(id uuid PRIMARY KEY,customer_id uuid,status text);
                        INSERT INTO connector.supported_servers VALUES(1,'Database','PostgreSQL');
                        """);
                    String customer=UUID.randomUUID().toString(), project=UUID.randomUUID().toString(), other=UUID.randomUUID().toString();
                    sql.execute("INSERT INTO event_manager.project VALUES('"+project+"','"+customer+"','ACTIVE'),('"+other+"','"+other+"','ACTIVE')");
                    JsonObject original = new JsonObject();
                    original.addProperty("host","localhost"); original.addProperty("port",5432); original.addProperty("database","example");
                    original.addProperty("username","reader"); original.addProperty("password","old-disposable-password");
                    ServiceCall createCall = new ServiceCall(); createCall.setType("create_customer_server");
                    JsonObject createParams = new JsonObject(); createParams.addProperty("id",99);
                    createParams.addProperty("customer_id",customer); createParams.addProperty("supported_server_id",1);
                    createParams.add("connection_properties",original.deepCopy()); createCall.setParams(createParams);
                    ServerHelper.encryptCustomerServer(createCall);
                    assertNotEquals(original.get("password"), createParams.getAsJsonObject("connection_properties").get("password"));
                    JsonObject encrypted = original.deepCopy(); ServerHelper.encryptConnectionProperties(1,encrypted);
                    try (var insert=connection.prepareStatement("INSERT INTO connector.customer_server VALUES(1,?::uuid,1,'Shared',?::jsonb)")) {
                        insert.setString(1,customer); insert.setString(2,encrypted.toString()); insert.executeUpdate();
                    }
                    var repository = new JdbcDittoeDiscoveryRepository();
                    assertTrue(repository.findScopedConnection(customer,project,1).isPresent());
                    assertTrue(repository.findScopedConnection(other,other,1).isEmpty());
                    assertTrue(repository.findScopedConnection(customer,other,1).isEmpty());
                    sql.execute("UPDATE event_manager.project SET status='ARCHIVED' WHERE id='"+project+"'");
                    assertTrue(repository.findScopedConnection(customer,project,1).isEmpty());
                    JsonObject changed = original.deepCopy(); changed.addProperty("password","new-disposable-password");
                    ServerHelper.encryptUpdatedConnectionProperties(connection,customer,1,1,changed);
                    assertEquals(encrypted.get("host"),changed.get("host"));
                    assertEquals(encrypted.get("port"),changed.get("port"));
                    assertNotEquals(encrypted.get("password"),changed.get("password"));
                    JsonObject plain = changed.deepCopy(); ServerHelper.decryptConnectionDetails(plain);
                    assertEquals("new-disposable-password",plain.get("password").getAsString());
                    JsonObject relocated = original.deepCopy(); relocated.addProperty("host","new-host");
                    ServerHelper.encryptUpdatedConnectionProperties(connection,customer,1,1,relocated);
                    assertNotEquals(encrypted.get("host"),relocated.get("host"));
                    assertThrows(java.sql.SQLException.class,()->ServerHelper.encryptUpdatedConnectionProperties(connection,other,1,1,original.deepCopy()));
                }
            } finally {
                ConnectionPool.closeAll(); previous.forEach(Environment::put); engineField.set(null,previousEngine);
                adminSql.execute("DROP DATABASE " + database);
            }
        }
    }
}
