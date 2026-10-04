package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.eventengine.spi.model.DbDiscoveredService;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FoundrySurfaceRepositoryPostgresTest {
    @Test void regenerationPreservesTheOtherSurface(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
        String jdbc = System.getenv("FOUNDRY_TEST_JDBC_URL");
        assumeTrue(jdbc != null && !jdbc.isBlank(), "Requires approved disposable PostgreSQL");
        String user = System.getenv("FOUNDRY_TEST_DB_USER");
        String password = System.getenv("FOUNDRY_TEST_DB_PASSWORD");
        String database = "foundry_repo_" + UUID.randomUUID().toString().replace("-", "");
        try (var admin = DriverManager.getConnection(jdbc, user, password); var adminSql = admin.createStatement()) {
            adminSql.execute("CREATE DATABASE " + database);
            try {
                String testJdbc = jdbc.substring(0, jdbc.lastIndexOf('/') + 1) + database;
                try (var connection = DriverManager.getConnection(testJdbc, user, password); var sql = connection.createStatement()) {
                    sql.execute("""
                        CREATE SCHEMA event_manager;
                        CREATE TABLE event_manager.project(id uuid PRIMARY KEY, customer_id uuid);
                        CREATE TABLE event_manager.foundry_project_profile(project_id uuid NOT NULL REFERENCES event_manager.project, surface_id uuid PRIMARY KEY, UNIQUE(project_id,surface_id));
                        CREATE TABLE event_manager.project_endpoint(id uuid PRIMARY KEY, project_id uuid NOT NULL, surface_id uuid NOT NULL,
                          service_type text,http_method text,route_path text,db_function text,schema_name text,description text,created_at timestamptz,
                          FOREIGN KEY(project_id,surface_id) REFERENCES event_manager.foundry_project_profile(project_id,surface_id));
                        CREATE TABLE event_manager.project_artifact(id uuid PRIMARY KEY, project_id uuid NOT NULL, surface_id uuid,
                          artifact_type text,version_number integer,content_sha256 text,lifecycle_state text,producer text,provenance text,
                          metadata jsonb,storage_reference text,content jsonb,created_at timestamptz,updated_at timestamptz,
                          FOREIGN KEY(project_id,surface_id) REFERENCES event_manager.foundry_project_profile(project_id,surface_id),
                          UNIQUE(project_id,surface_id,artifact_type,version_number), UNIQUE(project_id,surface_id,artifact_type,content_sha256));
                        """);
                    sql.execute(Files.readString(Path.of("../../scripts/manual/20260912_foundry_surface_artifact_store_issue_112.sql")));
                    String project = UUID.randomUUID().toString();
                    String first = UUID.randomUUID().toString();
                    String second = UUID.randomUUID().toString();
                    try (var insert = connection.prepareStatement("INSERT INTO event_manager.project VALUES (?::uuid,NULL)")) {
                        insert.setString(1, project); insert.executeUpdate();
                    }
                    try (var insert = connection.prepareStatement("INSERT INTO event_manager.foundry_project_profile VALUES (?::uuid,?::uuid)")) {
                        insert.setString(1, project); insert.setString(2, first); insert.executeUpdate();
                        insert.setString(2, second); insert.executeUpdate();
                    }
                    var repository = new FoundryGenerationRepository();
                    sql.execute("ALTER TABLE event_manager.foundry_project_profile ADD COLUMN generation_status text DEFAULT 'ready', ADD COLUMN generation_status_detail text DEFAULT 'unchanged', ADD COLUMN updated_at timestamptz");
                    var statuses = new FoundrySurfaceStatusRepository();
                    statuses.setStatus(connection, project, first, "generating", "starting");
                    statuses.setProgress(connection, project, first, "writing");
                    try (var state = connection.prepareStatement("SELECT generation_status,generation_status_detail FROM event_manager.foundry_project_profile WHERE surface_id=?::uuid")) {
                        state.setString(1, first);
                        try (var rows = state.executeQuery()) { assertTrue(rows.next()); assertEquals("generating",rows.getString(1)); assertEquals("writing",rows.getString(2)); }
                        state.setString(1, second);
                        try (var rows = state.executeQuery()) { assertTrue(rows.next()); assertEquals("ready",rows.getString(1)); assertEquals("unchanged",rows.getString(2)); }
                    }
                    assertThrows(java.sql.SQLException.class, () -> statuses.setStatus(connection, UUID.randomUUID().toString(), second, "error", "wrong project"));
                    repository.storeOwnedConnection(connection, project, first, List.of(endpoint("first")), "[]", "{}");
                    repository.storeOwnedConnection(connection, project, second, List.of(endpoint("second")), "[]", "{}");
                    repository.storeOwnedConnection(connection, project, first, List.of(endpoint("replacement")), "[{\"updated\":true}]", "{}");
                    sql.execute("ALTER TABLE event_manager.project ADD COLUMN name text DEFAULT 'Test project', ADD COLUMN status text DEFAULT 'ACTIVE'");
                    statuses.setStatus(connection, project, first, "ready", "complete");
                    // Simulate the previous installation, which stored only GENERATED artifacts.
                    sql.execute("UPDATE event_manager.project_artifact SET lifecycle_state='GENERATED'");
                    connection.commit();
                    String publicationMigration = Files.readString(Path.of("../../scripts/manual/20260912_foundry_published_artifacts_issue_112.sql"));
                    sql.execute(publicationMigration);
                    sql.execute(publicationMigration);
                    var registryReader = new FoundrySurfaceRegistryRepository();
                    var active = registryReader.activeRegistries(connection);
                    assertEquals(2, active.size());
                    assertEquals("[{\"updated\": true}]", active.stream().filter(row -> row.surfaceId().equals(first)).findFirst().orElseThrow().content());
                    assertEquals("[]", active.stream().filter(row -> row.surfaceId().equals(second)).findFirst().orElseThrow().content());
                    statuses.setStatus(connection, project, first, "error", "failed");
                    assertEquals(2, registryReader.activeRegistries(connection).size());
                    assertEquals("[{\"updated\": true}]", registryReader.activeRegistries(connection).stream()
                            .filter(row -> row.surfaceId().equals(first)).findFirst().orElseThrow().content());
                    statuses.setStatus(connection, project, first, "ready", "complete");
                    connection.commit();
                    String customer = UUID.randomUUID().toString();
                    try (var owner = connection.prepareStatement("UPDATE event_manager.project SET customer_id=?::uuid WHERE id=?::uuid")) {
                        owner.setString(1,customer); owner.setString(2,project); owner.executeUpdate();
                    }
                    sql.execute("CREATE SCHEMA connector; CREATE TABLE connector.customer_server(id integer PRIMARY KEY, connection_properties jsonb); INSERT INTO connector.customer_server VALUES (1,'{\"fixture\":\"first\"}'),(2,'{\"fixture\":\"second\"}'); ALTER TABLE event_manager.foundry_project_profile ADD COLUMN customer_server_id integer DEFAULT 1");
                    sql.execute("ALTER TABLE connector.customer_server ADD COLUMN customer_id uuid");
                    try (var owner = connection.prepareStatement("UPDATE connector.customer_server SET customer_id=?::uuid")) {
                        owner.setString(1,customer); owner.executeUpdate();
                    }
                    try (var source = connection.prepareStatement("UPDATE event_manager.foundry_project_profile SET customer_server_id=2 WHERE surface_id=?::uuid")) {
                        source.setString(1,second); source.executeUpdate();
                    }
                    String secondEndpoint;
                    try (var rows = sql.executeQuery("SELECT id::text FROM event_manager.project_endpoint WHERE service_type='second'")) {
                        assertTrue(rows.next()); secondEndpoint=rows.getString(1);
                    }
                    var inspector = new FoundryEndpointInspectionRepository();
                    var listed = com.google.gson.JsonParser.parseString(inspector.list(connection,project,second,customer)).getAsJsonArray();
                    assertEquals(1,listed.size());
                    assertEquals("second",listed.get(0).getAsJsonObject().get("service_type").getAsString());
                    assertEquals("[]",inspector.list(connection,project,second,UUID.randomUUID().toString()));
                    assertEquals("[]",inspector.list(connection,UUID.randomUUID().toString(),second,customer));
                    assertThrows(IllegalArgumentException.class,()->inspector.list(connection,project,null,customer));
                    var inspection = inspector.load(connection, secondEndpoint, project, customer);
                    assertEquals("[]",inspection.registryJson());
                    assertEquals("{\"fixture\": \"second\"}",inspection.connectionJson());
                    assertEquals(second,com.google.gson.JsonParser.parseString(inspection.endpointJson()).getAsJsonObject().get("surface_id").getAsString());
                    assertThrows(java.sql.SQLException.class, () -> inspector.load(connection,secondEndpoint,project,UUID.randomUUID().toString()));
                    assertThrows(java.sql.SQLException.class, () -> inspector.load(connection,secondEndpoint,UUID.randomUUID().toString(),customer));
                    try (var owner = connection.prepareStatement("UPDATE connector.customer_server SET customer_id=?::uuid WHERE id=2")) {
                        owner.setString(1,UUID.randomUUID().toString()); owner.executeUpdate();
                        assertThrows(java.sql.SQLException.class, () -> inspector.load(connection,secondEndpoint,project,customer));
                        owner.setString(1,customer); owner.executeUpdate();
                    }
                    var artifacts = new FoundryArtifactRepository();
                    var storedCollection = artifacts.store(connection,project,second,"postman_collection","{}","TEST");
                    assertEquals(second,storedCollection.surfaceId());
                    assertEquals(second,storedCollection.toJson().get("surface_id").getAsString());
                    assertEquals("[]",artifacts.latestContent(connection,project,second,customer,"service_registry"));
                    assertEquals("[{\"updated\": true}]",artifacts.latestContent(connection,project,first,customer,"service_registry"));
                    assertNull(artifacts.latestContent(connection,project,second,UUID.randomUUID().toString(),"service_registry"));
                    assertNull(artifacts.latestContent(connection,UUID.randomUUID().toString(),second,customer,"service_registry"));
                    connection.commit();
                    try (var rows = sql.executeQuery("SELECT service_type FROM event_manager.project_endpoint ORDER BY service_type")) {
                        assertTrue(rows.next()); assertEquals("replacement", rows.getString(1));
                        assertTrue(rows.next()); assertEquals("second", rows.getString(1));
                        assertFalse(rows.next());
                    }
                    try (var versions = connection.prepareStatement("SELECT max(version_number),count(*) FROM event_manager.project_artifact WHERE surface_id=?::uuid AND artifact_type='service_registry'")) {
                        versions.setString(1, first);
                        try(var rows=versions.executeQuery()) { assertTrue(rows.next()); assertEquals(2,rows.getInt(1)); assertEquals(2,rows.getInt(2)); }
                        versions.setString(1, second);
                        try(var rows=versions.executeQuery()) { assertTrue(rows.next()); assertEquals(1,rows.getInt(1)); assertEquals(1,rows.getInt(2)); }
                    }
                    assertThrows(java.sql.SQLException.class, () -> repository.storeOwnedConnection(connection,
                            UUID.randomUUID().toString(), second, List.of(), "[]", "{}"));
                    assertThrows(RuntimeException.class, () -> repository.storeOwnedConnection(connection,
                            project, first, List.of(endpoint("must_rollback")), "not valid JSON", "{}"));
                    var runtime = new com.everyarrow.eventengine.core.services.registry.ServiceRegistry();
                    var sync = new com.everyarrow.eventengine.core.services.registry.JsonServiceRegistrySyncServiceImpl(null, runtime);
                    Path activeFile = directory.resolve("service_registry_active.json");
                    FoundryJsonServiceRegistryWriter.write(activeFile, List.of(endpoint("replacement")));
                    String previousRegistry = Files.readString(activeFile);
                    sync.reloadFile(activeFile);
                    Path candidate = directory.resolve("candidate.json");
                    FoundryJsonServiceRegistryWriter.write(candidate, List.of(endpoint("candidate")));
                    String candidateRegistry = Files.readString(candidate);
                    var activationFailure = new java.sql.SQLException("Injected failure before metadata commit");
                    try (var target = DriverManager.getConnection(testJdbc, user, password); var targetSql = target.createStatement()) {
                        targetSql.execute("CREATE TABLE rollback_items(id integer PRIMARY KEY)");
                        targetSql.execute("CREATE FUNCTION rollback_items_count(params json) RETURNS json AS $$ SELECT '{\"count\":99}'::json $$ LANGUAGE sql");
                    }
                    assertSame(activationFailure, assertThrows(java.sql.SQLException.class, () -> {
                        try (var target = DriverManager.getConnection(testJdbc, user, password)) {
                            target.setAutoCommit(false);
                            FoundrySqlFunctionGenerator.generateForTables(target, "public", List.of("rollback_items"),
                                    directory.resolve("sql"), java.util.Map.of("rollback_items", List.of("count")));
                            repository.storeAndPublishOwnedConnection(connection, project, first,
                                    List.of(endpoint("candidate")), candidateRegistry, "{}", commit -> {
                                FoundryActiveRegistryPublisher.publish(activeFile, candidateRegistry,
                                        List.of(activeFile), sync::reloadFile, () -> {
                                            assertNotNull(runtime.findRestRoute("GET", "/candidate"));
                                            throw activationFailure;
                                        });
                                return null;
                            });
                        }
                    }));
                    try (var rows = sql.executeQuery("SELECT rollback_items_count('{}'::json)->>'count'")) {
                        assertTrue(rows.next()); assertEquals("99", rows.getString(1));
                    }
                    assertNotNull(runtime.findRestRoute("GET", "/replacement"));
                    assertNull(runtime.findRestRoute("GET", "/candidate"));
                    assertEquals(previousRegistry, Files.readString(activeFile));
                    assertEquals("[{\"updated\": true}]", artifacts.latestContent(connection, project, first, customer, "service_registry"));
                    try (var rows = sql.executeQuery("SELECT service_type FROM event_manager.project_endpoint ORDER BY service_type")) {
                        assertTrue(rows.next()); assertEquals("replacement", rows.getString(1));
                        assertTrue(rows.next()); assertEquals("second", rows.getString(1));
                        assertFalse(rows.next());
                    }
                    try (var rows = sql.executeQuery("SELECT count(*) FROM event_manager.project_endpoint")) {
                        assertTrue(rows.next()); assertEquals(2, rows.getInt(1));
                    }
                    connection.rollback();
                    repository.storeAndPublishOwnedConnection(connection, project, first, List.of(), "[]", "{}", commit -> {
                        FoundryActiveRegistryPublisher.publish(activeFile, "[]", List.of(activeFile), sync::reloadFile, commit);
                        return null;
                    });
                    statuses.setStatus(connection, project, first, "error", "later generation failed");
                    connection.commit();
                    sql.execute(publicationMigration);
                    var restored = registryReader.activeRegistries(connection);
                    assertEquals(2, restored.size());
                    assertEquals("[]", restored.stream().filter(row -> row.surfaceId().equals(first)).findFirst().orElseThrow().content());
                    assertNull(runtime.findRestRoute("GET", "/replacement"));
                    try (var published = connection.prepareStatement("SELECT version_number FROM event_manager.project_artifact WHERE surface_id=?::uuid AND artifact_type='service_registry' AND lifecycle_state='PUBLISHED'")) {
                        published.setString(1, first);
                        try (var rows = published.executeQuery()) {
                            assertTrue(rows.next()); assertEquals(1, rows.getInt(1)); assertFalse(rows.next());
                        }
                    }
                    connection.rollback();
                    var postman = artifacts.publishPostmanOwnedConnection(connection, project, first, customer,
                            "[]", "{\"info\":{\"name\":\"Published collection\"},\"item\":[]}");
                    assertEquals("postman_collection", postman.artifactType());
                    assertTrue(artifacts.latestContent(connection, project, first, customer, "postman_collection").contains("Published collection"));
                    assertEquals("40001", assertThrows(java.sql.SQLException.class, () ->
                            artifacts.publishPostmanOwnedConnection(connection, project, first, customer,
                                    "[{\"stale\":true}]", "{\"wrong\":true}")).getSQLState());
                    assertThrows(java.sql.SQLException.class, () ->
                            artifacts.publishPostmanOwnedConnection(connection, project, first, UUID.randomUUID().toString(),
                                    "[]", "{\"wrong\":true}"));
                    assertTrue(artifacts.latestContent(connection, project, first, customer, "postman_collection").contains("Published collection"));
                    assertEquals("{}", artifacts.latestContent(connection, project, second, customer, "postman_collection"));
                    connection.rollback();
                    Path deletionRegistry = directory.resolve("service_registry_" + first + ".json");
                    Files.writeString(deletionRegistry, "[{\"active\":true}]");
                    assertThrows(IllegalArgumentException.class, () -> FoundrySurfaceDeletion.delete(connection,
                            UUID.randomUUID().toString(), project, first, deletionRegistry, path -> {}));
                    assertThrows(IllegalArgumentException.class, () -> FoundrySurfaceDeletion.delete(connection,
                            customer, UUID.randomUUID().toString(), first, deletionRegistry, path -> {}));
                    assertThrows(java.io.IOException.class, () -> FoundrySurfaceDeletion.delete(connection,
                            customer, project, first, deletionRegistry, path -> { throw new java.io.IOException("reload failed"); }));
                    assertEquals("[{\"active\":true}]", Files.readString(deletionRegistry));
                    assertEquals(2, registryReader.activeRegistries(connection).size());
                    connection.commit();
                    FoundrySurfaceDeletion.delete(connection, customer, project, first, deletionRegistry, path -> {});
                    assertEquals("[]", Files.readString(deletionRegistry));
                    try (var rows = sql.executeQuery("SELECT status FROM event_manager.project")) {
                        assertTrue(rows.next()); assertEquals("ACTIVE", rows.getString(1));
                    }
                    try (var rows = sql.executeQuery("SELECT surface_id::text FROM event_manager.foundry_project_profile")) {
                        assertTrue(rows.next()); assertEquals(second, rows.getString(1)); assertFalse(rows.next());
                    }
                    assertEquals(1, registryReader.activeRegistries(connection).size());
                    connection.rollback();
                }
            } finally {
                adminSql.execute("DROP DATABASE " + database);
            }
        }
    }
    private static DbDiscoveredService endpoint(String name) {
        var annotations = new com.everyarrow.eventengine.spi.model.ServiceCallDefinition.Annotations();
        annotations.call = new com.everyarrow.eventengine.spi.model.ServiceCallDefinition.CallMeta();
        annotations.call.applicationKey = "TESTS";
        annotations.secured = new com.everyarrow.eventengine.spi.model.ServiceCallDefinition.SecuredMeta();
        annotations.secured.roles = List.of("system");
        annotations.secured.scopes = List.of("tests:execute");
        return new DbDiscoveredService("test", "public", name, name, "GET", "/" + name, "", "", "json", annotations);
    }
}
