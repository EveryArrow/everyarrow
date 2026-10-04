package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FoundryRenamePostgresTest {
    @Test void previewsConfirmsRejectsCollisionsAndPreservesPublishedRoutes() throws Exception {
        String jdbc=System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(jdbc!=null && !jdbc.isBlank(), "Requires disposable PostgreSQL");
        String user=System.getenv("FOUNDRY_TEST_DB_USER"), password=System.getenv("FOUNDRY_TEST_DB_PASSWORD");
        String database="foundry_rename_"+UUID.randomUUID().toString().replace("-", "");
        try(var admin=DriverManager.getConnection(jdbc,user,password); var ddl=admin.createStatement()) {
            ddl.execute("CREATE DATABASE "+database);
            try(var connection=DriverManager.getConnection(jdbc.substring(0,jdbc.lastIndexOf('/')+1)+database,user,password);
                var sql=connection.createStatement()) {
                sql.execute("""
                    CREATE SCHEMA event_manager;
                    CREATE TABLE event_manager.project(id uuid PRIMARY KEY,customer_id uuid,name text,status text,description text,updated_at timestamptz);
                    CREATE TABLE event_manager.foundry_project_profile(project_id uuid,surface_id uuid PRIMARY KEY,name text,updated_at timestamptz);
                    CREATE TABLE event_manager.project_endpoint(id uuid PRIMARY KEY,project_id uuid,surface_id uuid,http_method text,route_path text);
                    INSERT INTO event_manager.project VALUES
                      ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000010','Parent','ACTIVE',null,now()),
                      ('00000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000020','Other','ACTIVE',null,now());
                    INSERT INTO event_manager.foundry_project_profile VALUES
                      ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000101','Sales',now()),
                      ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000102','Support',now()),
                      ('00000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000103','Sales',now());
                    INSERT INTO event_manager.project_endpoint VALUES
                      ('00000000-0000-0000-0000-000000000201','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000101','GET','/parent/sales/customer'),
                      ('00000000-0000-0000-0000-000000000202','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000102','GET','/parent/support/ticket');
                    """);
                String migration=Files.readString(Path.of("../../scripts/manual/20260913_foundry_rename_confirmation_issue_112.sql"));
                sql.execute(migration); sql.execute(migration);
                sql.execute(Files.readString(Path.of("../../scripts/manual/20260914_foundry_surface_description_issue_117.sql")));
                sql.execute(Files.readString(Path.of("../../scripts/database-upgrades/everyarrow-foundry-surface-rename-service.sql")));
                JsonObject edit = JsonParser.parseString("""
                    {"project_id":"00000000-0000-0000-0000-000000000001",
                     "customer_id":"00000000-0000-0000-0000-000000000010","surface_id":"00000000-0000-0000-0000-000000000101",
                     "name":"Sales","description":"Customer API","preview":true}
                    """).getAsJsonObject();
                FoundrySurfaceRename.execute(connection, edit);
                assertEquals("", scalar(connection,"SELECT description FROM event_manager.foundry_project_profile WHERE surface_id='00000000-0000-0000-0000-000000000101'"));
                edit.addProperty("preview",false);
                FoundrySurfaceRename.execute(connection, edit);
                assertEquals("Customer API", scalar(connection,"SELECT description FROM event_manager.foundry_project_profile WHERE surface_id='00000000-0000-0000-0000-000000000101'"));
                edit.addProperty("customer_id","00000000-0000-0000-0000-000000000020");
                edit.addProperty("description","Wrong owner");
                assertThrows(SQLException.class, () -> FoundrySurfaceRename.execute(connection, edit));
                assertEquals("Customer API", scalar(connection,"SELECT description FROM event_manager.foundry_project_profile WHERE surface_id='00000000-0000-0000-0000-000000000101'"));
                connection.setAutoCommit(true);
                JsonObject input=JsonParser.parseString("""
                    {"id":"00000000-0000-0000-0000-000000000001","project_id":"00000000-0000-0000-0000-000000000001",
                     "customer_id":"00000000-0000-0000-0000-000000000010","surface_id":"00000000-0000-0000-0000-000000000101",
                     "name":"Commerce","preview":true}
                    """).getAsJsonObject();
                JsonObject preview=call(connection,input,false);
                assertEquals("Sales",preview.get("old_name").getAsString());
                assertEquals("/parent/commerce/customer",preview.getAsJsonArray("route_changes").get(0).getAsJsonObject().get("new_url").getAsString());
                assertEquals("Sales", scalar(connection,"SELECT name FROM event_manager.foundry_project_profile WHERE surface_id='00000000-0000-0000-0000-000000000101'"));
                input.addProperty("name","Support!!!");
                assertThrows(SQLException.class,()->call(connection,input,false));
                input.addProperty("name","Commerce"); input.addProperty("preview",false);
                assertThrows(SQLException.class,()->call(connection,input,false));
                confirm(input,preview);
                call(connection,input,false);
                assertEquals("Commerce",scalar(connection,"SELECT name FROM event_manager.foundry_project_profile WHERE surface_id='00000000-0000-0000-0000-000000000101'"));
                assertEquals("/parent/sales/customer",scalar(connection,"SELECT route_path FROM event_manager.project_endpoint WHERE id='00000000-0000-0000-0000-000000000201'"));
                // Simulate later publication before checking a project-wide rename.
                sql.execute("UPDATE event_manager.project_endpoint SET route_path='/parent/commerce/customer' WHERE id='00000000-0000-0000-0000-000000000201'");
                input.remove("surface_id"); input.addProperty("name","Renamed"); input.addProperty("preview",true);
                preview=call(connection,input,true);
                assertEquals(2,preview.getAsJsonArray("route_changes").size());
                input.addProperty("name","OTHER");
                assertEquals("error",call(connection,input,true).get("status").getAsString());
                input.addProperty("name","Renamed"); confirm(input,preview);
                input.addProperty("expected_name","stale");
                assertEquals("error",call(connection,input,true).get("status").getAsString());
                assertEquals("Parent",scalar(connection,"SELECT name FROM event_manager.project WHERE id='00000000-0000-0000-0000-000000000001'"));
                confirm(input,preview);
                input.add("expected_route_changes",JsonParser.parseString("[]"));
                assertEquals("error",call(connection,input,true).get("status").getAsString());
                confirm(input,preview);
                input.addProperty("customer_id","00000000-0000-0000-0000-000000000020");
                assertEquals("error",call(connection,input,true).get("status").getAsString());
                input.addProperty("customer_id","00000000-0000-0000-0000-000000000010");
                assertEquals("Renamed",call(connection,input,true).get("name").getAsString());
                assertEquals("/parent/commerce/customer",scalar(connection,"SELECT route_path FROM event_manager.project_endpoint WHERE id='00000000-0000-0000-0000-000000000201'"));
            } finally { ddl.execute("DROP DATABASE "+database+" WITH (FORCE)"); }
        }
    }
    private static void confirm(JsonObject input, JsonObject preview) {
        input.addProperty("preview",false); input.addProperty("confirmed",true);
        input.add("expected_name",preview.get("old_name")); input.add("expected_route_changes",preview.get("route_changes"));
    }
    private static JsonObject call(Connection connection,JsonObject input,boolean project) throws SQLException {
        try(var statement=connection.prepareStatement(project?"SELECT event_manager.project_update(?::json)":"SELECT event_manager.foundry_rename(?::json,'surface')")) {
            statement.setString(1,input.toString());
            try(var rows=statement.executeQuery()) { assertTrue(rows.next()); return JsonParser.parseString(rows.getString(1)).getAsJsonObject(); }
        }
    }
    private static String scalar(Connection connection,String query) throws SQLException {
        try(var statement=connection.createStatement();var rows=statement.executeQuery(query)) { assertTrue(rows.next());return rows.getString(1); }
    }
}
