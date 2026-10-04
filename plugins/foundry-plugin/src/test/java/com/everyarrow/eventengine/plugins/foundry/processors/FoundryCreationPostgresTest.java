package com.everyarrow.eventengine.plugins.foundry.processors;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FoundryCreationPostgresTest {
    @Test void createsNamedSurfaceUnderExistingOwnedProject() throws Exception {
        String jdbc=System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(jdbc!=null && !jdbc.isBlank(),"Requires approved disposable PostgreSQL");
        String user=System.getenv("FOUNDRY_TEST_DB_USER"), password=System.getenv("FOUNDRY_TEST_DB_PASSWORD");
        String database="foundry_create_"+UUID.randomUUID().toString().replace("-","");
        Map<String,String> previous=new LinkedHashMap<>();
        try(var admin=DriverManager.getConnection(jdbc,user,password);var adminSql=admin.createStatement()) {
            adminSql.execute("CREATE DATABASE "+database);
            try {
                String testJdbc=jdbc.substring(0,jdbc.lastIndexOf('/')+1)+database;
                try(var connection=DriverManager.getConnection(testJdbc,user,password);var sql=connection.createStatement()) {
                    var identity = com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections.identify(connection);
                    assertNotEquals(com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections.identify(admin), identity);
                    URI endpoint = URI.create(testJdbc.substring(5));
                    sql.execute("CREATE TABLE generated_resource(id integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY, serial_id bigserial, calculated integer GENERATED ALWAYS AS (id+1) STORED)");
                    sql.execute("CREATE SCHEMA a; CREATE SCHEMA ab; CREATE TABLE a.bc(id integer); CREATE TABLE ab.c(value text)");
                    var discovery = new com.everyarrow.dittoe.io.database.servers.postgresql.PostgreSQLServer(true);
                    discovery.setConnectionDetails(Map.of("host",endpoint.getHost(),"port",Integer.toString(endpoint.getPort()),
                            "database",database,"user",user,"password",password));
                    try {
                        var resources = discovery.getResources();
                        assertEquals(2, resources.stream().filter(resource -> java.util.Set.of("a", "ab")
                                .contains(resource.getResourceProperties().get("schema"))).count());
                        var discovered = resources.stream()
                                .filter(resource -> resource.getResourceName().equals("generated_resource")).findFirst().orElseThrow();
                        var ownedColumns = new java.util.HashSet<>(java.util.List.of(
                                discovered.getResourceProperties().get("databaseOwnedColumns").split(",")));
                        assertEquals(com.everyarrow.utilities.db.MetadataUtils.getTableMetadata(connection, "public", "generated_resource")
                                .getDatabaseOwnedInsertColumns(), ownedColumns);
                    } finally { discovery.close(); }
                    String aliasJdbc = testJdbc.replace(endpoint.getHost(), "localhost");
                    try (var alias = DriverManager.getConnection(aliasJdbc, user, password)) {
                        assertEquals(identity, com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections.identify(alias));
                    }
                    sql.execute("""
                        CREATE SCHEMA event_manager; CREATE SCHEMA connector; CREATE SCHEMA pipeline;
                        CREATE TABLE pipeline.pipeline_metadata(project_id uuid,source_server_id integer,target_server_id integer);
                        CREATE TABLE event_manager.project(id uuid PRIMARY KEY,customer_id uuid,name text,status text,created_at timestamptz DEFAULT now(),updated_at timestamptz DEFAULT now());
                        CREATE TABLE connector.supported_servers(id integer PRIMARY KEY,type text,name text);
                        CREATE TABLE connector.customer_server(id integer PRIMARY KEY,customer_id uuid,supported_server_id integer,connection_properties jsonb,verified_database_identity jsonb,name text,created_at timestamptz DEFAULT now(),updated_at timestamptz DEFAULT now());
                        CREATE TABLE public.items(id integer PRIMARY KEY);
                        CREATE TABLE public.other_items(id integer PRIMARY KEY);
                        CREATE TABLE public.race_items(id integer PRIMARY KEY);
                        CREATE TABLE event_manager.foundry_project_profile(project_id uuid,surface_id uuid PRIMARY KEY,name text NOT NULL,description text NOT NULL DEFAULT '',customer_server_id integer,model_id uuid,schema_name text,selected_tables jsonb,table_functions jsonb,generation_status text,created_at timestamptz,updated_at timestamptz);
                        CREATE TABLE event_manager.project_connection(project_id uuid,customer_server_id integer,status text,provenance text,created_at timestamptz,updated_at timestamptz);
                        CREATE UNIQUE INDEX active_connection ON event_manager.project_connection(project_id,customer_server_id) WHERE status='ACTIVE';
                        INSERT INTO connector.supported_servers VALUES(1,'Database');
                        """);
                    String sharedConnections = java.nio.file.Files.readString(java.nio.file.Path.of(
                            "../../scripts/manual/20260913_shared_connections_issue_115.sql"))
                            .replace("\\set ON_ERROR_STOP on", "");
                    sql.execute(sharedConnections);
                    String project=UUID.randomUUID().toString(),customer=UUID.randomUUID().toString();
                    try(var insert=connection.prepareStatement("INSERT INTO event_manager.project(id,customer_id,name,status) VALUES(?::uuid,?::uuid,'Parent','ACTIVE')")) {
                        insert.setString(1,project);insert.setString(2,customer);insert.executeUpdate();
                    }
                    JsonObject details = new JsonObject();
                    details.addProperty("host", endpoint.getHost()); details.addProperty("port", endpoint.getPort());
                    details.addProperty("database", database); details.addProperty("username", user); details.addProperty("password", password);
                    try(var insert=connection.prepareStatement("INSERT INTO connector.customer_server(id,customer_id,supported_server_id,connection_properties) VALUES(?,?::uuid,1,?::jsonb)")) {
                        insert.setInt(1,1);insert.setString(2,customer);insert.setString(3,details.toString());insert.executeUpdate();
                        details.addProperty("host","localhost");
                        insert.setInt(1,2);insert.setString(3,details.toString());insert.executeUpdate();
                    }
                    URI address=URI.create(jdbc.substring(5));
                    Map<String,String> config=Map.of("DB_HOST",address.getHost(),"DB_PORT",Integer.toString(address.getPort()),"DB_NAME",database,"DB_USERNAME",user,"DB_PASSWORD",password,"DB_SSL_MODE","disable","EA_EVENT_MANAGER_MODE","database");
                    config.forEach((key,value)->{previous.put(key,Environment.getInstance().get(key,""));Environment.put(key,value);});
                    JsonObject params=new JsonObject();
                    params.addProperty("project_id",project);params.addProperty("customer_id",customer);
                    params.addProperty("description","Customer API");
                    params.addProperty("surface_name","Sales");params.addProperty("customer_server_id",1);
                    params.add("selected_tables",JsonParser.parseString("[\"public.items\"]"));
                    var created=create(params);
                    assertEquals(project,created.get("id").getAsString());
                    assertEquals("Sales",created.get("surface_name").getAsString());
                    assertNotEquals(project,created.get("surface_id").getAsString());
                    var resolver = new com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver(key -> null);
                    String binding = com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver.reference(project, 1);
                    try (var selected = resolver.open(binding, database)) {
                        assertEquals(identity, com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections.identify(selected));
                    }
                    assertThrows(java.sql.SQLException.class, () -> resolver.open(binding, "wrong_database"));
                    assertThrows(java.sql.SQLException.class, () -> resolver.open(
                            com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver.reference(project, 2), database));
                    String prefix = com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver.environmentPrefix(binding);
                    Map<String,String> exportedConnection = Map.of(prefix+"HOST", endpoint.getHost(),
                            prefix+"PORT",Integer.toString(endpoint.getPort()),prefix+"DATABASE",database,
                            prefix+"USERNAME",user,prefix+"PASSWORD",password);
                    var deployedResolver = new com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver(exportedConnection::get);
                    try (var selected = deployedResolver.open(binding, database)) {
                        assertEquals(identity, com.everyarrow.eventengine.plugins.foundry.domain.FoundryDatabaseConnections.identify(selected));
                    }
                    var wrongEndpoint = new LinkedHashMap<>(exportedConnection);
                    wrongEndpoint.put(prefix + "PORT", "1");
                    var unavailableResolver = new com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver(wrongEndpoint::get);
                    // The healthy platform pool has this same database name: a failed selected endpoint must not use it.
                    assertThrows(java.sql.SQLException.class, () -> unavailableResolver.open(binding, database));
                    var incompleteResolver = new com.everyarrow.eventengine.plugins.foundry.domain.FoundryConnectionResolver(
                            key -> key.equals(prefix+"HOST") ? endpoint.getHost() : null);
                    assertThrows(java.sql.SQLException.class, () -> incompleteResolver.open(binding, database));
                    try(var rows=sql.executeQuery("SELECT name,selected_tables::text,description FROM event_manager.foundry_project_profile")) {
                        assertTrue(rows.next());assertEquals("Sales",rows.getString(1));assertEquals("[\"public.items\"]",rows.getString(2));assertEquals("Customer API",rows.getString(3));assertFalse(rows.next());
                    }
                    try(var rows=sql.executeQuery("SELECT count(*) FROM event_manager.project")) {assertTrue(rows.next());assertEquals(1,rows.getInt(1));}
                    params.add("selected_tables",JsonParser.parseString("[\"public.other_items\"]"));
                    params.addProperty("surface_name","Sales!!!");
                    assertTrue(assertThrows(IllegalArgumentException.class, () -> create(params)).getMessage().contains("conflicts"));
                    connection.setAutoCommit(false);
                    assertEquals("/parent/sales", com.everyarrow.eventengine.plugins.foundry.domain.FoundryRouteNames.validateCurrent(
                        connection, project, created.get("surface_id").getAsString()));
                    assertTrue(assertThrows(IllegalArgumentException.class, () ->
                        com.everyarrow.eventengine.plugins.foundry.domain.FoundryRouteNames.validate(
                            connection, UUID.randomUUID().toString(), null, "PARENT", "Sales"))
                        .getMessage().contains("Project name conflicts"));
                    connection.rollback();
                    connection.setAutoCommit(true);
                    params.addProperty("surface_name","Other");
                    var secondSurface=create(params);
                    assertNotEquals(created.get("surface_id"),secondSurface.get("surface_id"));
                    // Consumers reference the shared connection directly; no association is created.
                    try (var rows = sql.executeQuery("SELECT count(*) FROM event_manager.project_connection")) {
                        assertTrue(rows.next());
                        assertEquals(0, rows.getInt(1));
                    }
                    try (var rows = sql.executeQuery("SELECT count(*) FROM connector.customer_server")) {
                        assertTrue(rows.next());
                        assertEquals(2, rows.getInt(1));
                    }
                    sql.execute("ALTER TABLE event_manager.foundry_project_profile ADD COLUMN generation_status_detail text; CREATE TABLE event_manager.model(id uuid,name text); CREATE TABLE event_manager.project_endpoint(id uuid,project_id uuid,surface_id uuid)");
                    var inspection = new JsonObject();
                    inspection.addProperty("id",project); inspection.addProperty("customer_id",customer);
                    inspection.add("surface_id",secondSurface.get("surface_id"));
                    assertEquals("Other",inspect(inspection).get("surface_name").getAsString());
                    inspection.add("surface_id",created.get("surface_id"));
                    assertEquals("Sales",inspect(inspection).get("surface_name").getAsString());
                    inspection.addProperty("surface_id",UUID.randomUUID().toString());
                    assertThrows(java.sql.SQLException.class,()->inspect(inspection));
                    var overview = new com.everyarrow.eventengine.plugins.foundry.domain.FoundryProjectOverviewRepository();
                    var projects = JsonParser.parseString(overview.list(connection,customer,project)).getAsJsonArray();
                    assertEquals(1,projects.size());
                    var surfaces=projects.get(0).getAsJsonObject().getAsJsonArray("surfaces");
                    assertEquals(2,surfaces.size());
                    assertEquals("Other",surfaces.get(0).getAsJsonObject().get("surface_name").getAsString());
                    assertEquals("Sales",surfaces.get(1).getAsJsonObject().get("surface_name").getAsString());
                    assertEquals("[]",overview.list(connection,UUID.randomUUID().toString(),project));
                    assertEquals("[]",overview.list(connection,customer,UUID.randomUUID().toString()));
                    params.addProperty("customer_server_id",2);
                    params.addProperty("surface_name","Alias collision");
                    params.add("selected_tables",JsonParser.parseString("[\"public.items\"]"));
                    assertEquals("23505",assertThrows(java.sql.SQLException.class,()->create(params)).getSQLState());
                    String otherProject=UUID.randomUUID().toString();
                    try(var insert=connection.prepareStatement("INSERT INTO event_manager.project(id,customer_id,name,status) VALUES(?::uuid,?::uuid,'Other','ACTIVE')")) {
                        insert.setString(1,otherProject);insert.setString(2,customer);insert.executeUpdate();
                    }
                    params.addProperty("project_id",otherProject);
                    assertEquals("23505",assertThrows(java.sql.SQLException.class,()->create(params)).getSQLState());
                    var start = new java.util.concurrent.CountDownLatch(1);
                    try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
                        var firstRequest = params.deepCopy();
                        firstRequest.addProperty("surface_name","Race one");
                        firstRequest.add("selected_tables",JsonParser.parseString("[\"public.race_items\"]"));
                        var secondRequest = firstRequest.deepCopy();
                        secondRequest.addProperty("surface_name","Race two");
                        var firstAttempt = workers.submit(() -> createAfterSignal(start, firstRequest));
                        var secondAttempt = workers.submit(() -> createAfterSignal(start, secondRequest));
                        start.countDown();
                        var results = java.util.List.of(firstAttempt.get(15,java.util.concurrent.TimeUnit.SECONDS),
                                secondAttempt.get(15,java.util.concurrent.TimeUnit.SECONDS));
                        assertEquals(1,results.stream().filter("created"::equals).count());
                        assertEquals(1,results.stream().filter("23505"::equals).count());
                    }
                    String selectedSurface = created.get("surface_id").getAsString();
                    connection.setAutoCommit(false);
                    try {
                        com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.validateExisting(
                                connection,project,customer,selectedSurface);
                        assertThrows(java.sql.SQLException.class, () ->
                                com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.validateExisting(
                                        connection,otherProject,customer,selectedSurface));
                        try (var change = connection.prepareStatement("UPDATE event_manager.foundry_project_profile SET selected_tables='[\"public.items\"]'::jsonb WHERE surface_id=?::uuid")) {
                            change.setString(1,secondSurface.get("surface_id").getAsString());
                            change.executeUpdate();
                        }
                        assertEquals("23505",assertThrows(java.sql.SQLException.class, () ->
                                com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.validateExisting(
                                        connection,project,customer,selectedSurface)).getSQLState());
                    } finally {
                        connection.rollback();
                        connection.setAutoCommit(true);
                    }

                    assertEquals(selectedSurface, generationProfile(project,customer,selectedSurface).get("surface_id").getAsString());
                    assertThrows(java.sql.SQLException.class, () -> generationProfile(project,UUID.randomUUID().toString(),selectedSurface));
                    try (var transfer = connection.prepareStatement("UPDATE connector.customer_server SET customer_id=?::uuid WHERE id=1")) {
                        transfer.setString(1,UUID.randomUUID().toString());
                        transfer.executeUpdate();
                    }
                    assertThrows(java.sql.SQLException.class, () -> generationProfile(project,customer,selectedSurface));
                    params.addProperty("customer_id",UUID.randomUUID().toString());
                    assertThrows(java.sql.SQLException.class,()->create(params));
                    try (var restoreOwner = connection.prepareStatement("UPDATE connector.customer_server SET customer_id=?::uuid WHERE id=1")) {
                        restoreOwner.setString(1, customer); restoreOwner.executeUpdate();
                    }
                    try (var usage = connection.prepareStatement("SELECT event_manager.project_connection_select_by_project_id(?::json)::text")) {
                        JsonObject request = new JsonObject(); request.addProperty("project_id", project); request.addProperty("customer_id",customer);
                        usage.setString(1, request.toString());
                        try (var rows = usage.executeQuery()) { assertTrue(rows.next()); assertEquals(1,JsonParser.parseString(rows.getString(1)).getAsJsonArray().size()); }
                        sql.execute("INSERT INTO pipeline.pipeline_metadata VALUES('"+project+"',2,1)");
                        try (var rows = usage.executeQuery()) { assertTrue(rows.next()); assertEquals(2,JsonParser.parseString(rows.getString(1)).getAsJsonArray().size()); }
                        request.addProperty("customer_id",UUID.randomUUID().toString()); usage.setString(1,request.toString());
                        try (var rows = usage.executeQuery()) { assertTrue(rows.next()); assertEquals("error",JsonParser.parseString(rows.getString(1)).getAsJsonObject().get("status").getAsString()); }
                    }
                    String unrelatedDatabase = "foundry_unrelated_" + UUID.randomUUID().toString().replace("-", "");
                    adminSql.execute("CREATE DATABASE " + unrelatedDatabase);
                    try {
                        JsonObject unrelatedDetails = details.deepCopy();
                        unrelatedDetails.addProperty("database", unrelatedDatabase);
                        try (var insert = connection.prepareStatement("INSERT INTO connector.customer_server(id,customer_id,supported_server_id,connection_properties) VALUES(3,?::uuid,1,?::jsonb)")) {
                            insert.setString(1,customer); insert.setString(2,unrelatedDetails.toString()); insert.executeUpdate();
                        }
                        // Verify before retaining an owner, exactly as discovery does for a new connection.
                        com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.occupiedTables(connection,customer,3);
                        String unrelatedSurface = UUID.randomUUID().toString();
                        try (var insert = connection.prepareStatement("INSERT INTO event_manager.foundry_project_profile(project_id,surface_id,name,customer_server_id,schema_name,selected_tables) VALUES(?::uuid,?::uuid,'Unrelated',3,'public','[\"items\"]')")) {
                            insert.setString(1,project); insert.setString(2,unrelatedSurface); insert.executeUpdate();
                        }
                        sql.execute("UPDATE connector.customer_server SET connection_properties=jsonb_set(connection_properties,'{password}','\"expired\"') WHERE id=3");
                        try (var rows = sql.executeQuery("SELECT verified_database_identity IS NOT NULL FROM connector.customer_server WHERE id=3")) {
                            assertTrue(rows.next()); assertTrue(rows.getBoolean(1));
                        }
                        // The invalid password must not be consulted for a healthy selected connection.
                        assertFalse(com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.occupiedTables(connection,customer,2).isEmpty());
                        sql.execute("UPDATE connector.customer_server SET connection_properties=jsonb_set(connection_properties,'{port}','1') WHERE id=3");
                        try (var rows = sql.executeQuery("SELECT verified_database_identity IS NULL FROM connector.customer_server WHERE id=3")) {
                            assertTrue(rows.next()); assertTrue(rows.getBoolean(1));
                        }
                        assertTrue(assertThrows(java.sql.SQLException.class, () ->
                                com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.occupiedTables(connection,customer,2))
                                .getMessage().contains("identity verification"));
                        sql.execute("DELETE FROM event_manager.foundry_project_profile WHERE customer_server_id=3");
                        sql.execute("DELETE FROM connector.customer_server WHERE id=3");
                    } finally { adminSql.execute("DROP DATABASE " + unrelatedDatabase); }
                    sql.execute("ALTER TABLE event_manager.project_connection ADD COLUMN source_customer_server_id integer");
                    String lifecycle = java.nio.file.Files.readString(java.nio.file.Path.of(
                            "../../scripts/manual/20260913_project_connection_lifecycle_issue_112.sql"))
                            .replace("\\set ON_ERROR_STOP on", "");
                    sql.execute(lifecycle);
                    assertEquals("23503", assertThrows(java.sql.SQLException.class,
                            () -> sql.execute("DELETE FROM connector.customer_server WHERE id=1")).getSQLState());
                    sql.execute(sharedConnections);
                    assertEquals("23503", assertThrows(java.sql.SQLException.class,
                            () -> sql.execute("DELETE FROM connector.customer_server WHERE id=1")).getSQLState());
                    // A pipeline alone is sufficient to protect its connection; association history is irrelevant.
                    sql.execute("INSERT INTO connector.customer_server(id,customer_id,supported_server_id,connection_properties) SELECT 4,customer_id,supported_server_id,connection_properties FROM connector.customer_server WHERE id=1");
                    String pipelineProject = UUID.randomUUID().toString();
                    sql.execute("INSERT INTO event_manager.project(id,customer_id,name,status) VALUES('"+pipelineProject+"','"+customer+"','Pipeline only','ACTIVE')");
                    sql.execute("INSERT INTO pipeline.pipeline_metadata VALUES('"+pipelineProject+"',4,NULL)");
                    assertEquals("23503",assertThrows(java.sql.SQLException.class,()->sql.execute("DELETE FROM connector.customer_server WHERE id=4")).getSQLState());
                    sql.execute("UPDATE event_manager.project SET status='ARCHIVED' WHERE id='"+pipelineProject+"'");
                    sql.execute("DELETE FROM connector.customer_server WHERE id=4");
                    assertEquals("23503",assertThrows(java.sql.SQLException.class,()->sql.execute("UPDATE event_manager.project SET status='ACTIVE' WHERE id='"+pipelineProject+"'")).getSQLState());
                    sql.execute("UPDATE event_manager.project SET status='ARCHIVED' WHERE id='" + project + "'");
                    assertThrows(java.sql.SQLException.class, () -> resolver.open(binding, database));
                    var ownedTable = new com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableSelection.SelectedTable("public", "items");
                    assertFalse(com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.occupiedTables(connection,customer,2).contains(ownedTable));
                    sql.execute("DELETE FROM connector.customer_server WHERE id=1");
                    assertFalse(com.everyarrow.eventengine.plugins.foundry.domain.FoundryTableOwnership.occupiedTables(connection,customer,2).contains(ownedTable));
                    assertEquals("23503", assertThrows(java.sql.SQLException.class,
                            () -> sql.execute("UPDATE event_manager.project SET status='ACTIVE' WHERE id='" + project + "'")).getSQLState());
                    sql.execute(lifecycle);
                    sql.execute(sharedConnections);
                }
            } finally {
                ConnectionPool.closeAll();previous.forEach(Environment::put);
                adminSql.execute("DROP DATABASE "+database);
            }
        }
    }
    private static JsonObject generationProfile(String project, String customer, String surface) throws Exception {
        var method = FoundryEventHandler.class.getDeclaredMethod("getProjectWithServer",String.class,String.class,String.class);
        method.setAccessible(true);
        try { return (JsonObject) method.invoke(new FoundryEventHandler(null),project,customer,surface); }
        catch (java.lang.reflect.InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception exception) throw exception;
            throw new AssertionError(failure.getCause());
        }
    }
    private static JsonObject create(JsonObject params) throws Exception {
        var method=FoundryEventHandler.class.getDeclaredMethod("createProject",ServiceCall.class);
        method.setAccessible(true);
        ServiceCall call=new ServiceCall();call.setParams(params);
        try {return (JsonObject)method.invoke(new FoundryEventHandler(null),call);}
        catch(java.lang.reflect.InvocationTargetException failure) {
            if(failure.getCause() instanceof Exception exception) throw exception;
            throw new AssertionError(failure.getCause());
        }
    }
    private static String createAfterSignal(java.util.concurrent.CountDownLatch start, JsonObject params) throws Exception {
        start.await();
        try { create(params); return "created"; }
        catch (java.sql.SQLException failure) { return failure.getSQLState(); }
    }
    private static JsonObject inspect(JsonObject params) throws Exception {
        var method=FoundryQueryHandler.class.getDeclaredMethod("getProject",ServiceCall.class);
        method.setAccessible(true);
        var call=new ServiceCall();call.setParams(params);
        try {return JsonParser.parseString((String)method.invoke(new FoundryQueryHandler(null),call)).getAsJsonObject();}
        catch(java.lang.reflect.InvocationTargetException failure) {
            if(failure.getCause() instanceof Exception exception) throw exception;
            throw new AssertionError(failure.getCause());
        }
    }
}
