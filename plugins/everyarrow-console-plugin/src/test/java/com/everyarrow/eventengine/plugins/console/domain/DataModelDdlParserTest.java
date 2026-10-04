package com.everyarrow.eventengine.plugins.console.domain;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataModelDdlParserTest {
    @Test
    void preservesColumnDefaultsInModelAndFieldMetadata() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE TABLE widget (
                    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
                    quantity integer NOT NULL DEFAULT 0,
                    active boolean NOT NULL DEFAULT true,
                    note text DEFAULT 'not null is text',
                    created_at timestamptz NOT NULL DEFAULT now()
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonArray columns = result.modelDefinition()
                .getAsJsonArray("tables").get(0).getAsJsonObject()
                .getAsJsonArray("columns");
        assertEquals("gen_random_uuid()", column(columns, "id").get("default_expression").getAsString());
        assertEquals("0", column(columns, "quantity").get("default_expression").getAsString());
        assertEquals("true", column(columns, "active").get("default_expression").getAsString());
        assertEquals("'not null is text'", column(columns, "note").get("default_expression").getAsString());
        assertEquals("now()", column(columns, "created_at").get("default_expression").getAsString());
        assertEquals("gen_random_uuid()",
                column(result.fieldMetadata(), "id").get("default_expression").getAsString());
    }

    @Test
    void preservesInlineAndCompositeUniqueConstraints() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE TABLE season (
                    season_id uuid PRIMARY KEY,
                    league_id uuid NOT NULL,
                    external_key text UNIQUE,
                    CONSTRAINT season_id_league_unique UNIQUE (season_id, league_id)
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonArray constraints = result.modelDefinition()
                .getAsJsonArray("tables").get(0).getAsJsonObject()
                .getAsJsonArray("unique_constraints");
        assertEquals("[[\"external_key\"],[\"season_id\",\"league_id\"]]",
                constraints.toString());
    }

    @Test
    void separatesTrailingInlineUniqueFromColumnDefault() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE TABLE patient (
                    patient_id bigint PRIMARY KEY,
                    public_id uuid NOT NULL DEFAULT gen_random_uuid() UNIQUE
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonObject publicId = column(
                result.modelDefinition()
                        .getAsJsonArray("tables").get(0).getAsJsonObject()
                        .getAsJsonArray("columns"),
                "public_id");
        assertEquals("uuid", publicId.get("type").getAsString());
        assertEquals("gen_random_uuid()", publicId.get("default_expression").getAsString());
        assertTrue(publicId.get("unique").getAsBoolean());
    }

    @Test
    void separatesInlineCheckWithoutWhitespaceFromColumnDefault() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE TABLE triage (
                    priority smallint NOT NULL DEFAULT 1 CHECK(priority > 0)
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonObject priority = column(
                result.modelDefinition()
                        .getAsJsonArray("tables").get(0).getAsJsonObject()
                        .getAsJsonArray("columns"),
                "priority");
        assertEquals("smallint", priority.get("type").getAsString());
        assertEquals("1", priority.get("default_expression").getAsString());
    }

    @Test
    void preservesPostgresArrayDefaultsWithCommas() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE TABLE menu (
                    menu_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                    available_weekdays smallint[] NOT NULL DEFAULT ARRAY[0,1,2,3,4,5,6],
                    service_modes text[] NOT NULL DEFAULT ARRAY['dine_in','takeaway']::text[],
                    CHECK (available_weekdays <@ ARRAY[0,1,2,3,4,5,6]::smallint[])
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonArray columns = result.modelDefinition()
                .getAsJsonArray("tables").get(0).getAsJsonObject()
                .getAsJsonArray("columns");
        assertEquals(3, columns.size());
        assertEquals("ARRAY[0,1,2,3,4,5,6]",
                column(columns, "available_weekdays").get("default_expression").getAsString());
        assertEquals("ARRAY['dine_in','takeaway']::text[]",
                column(columns, "service_modes").get("default_expression").getAsString());
    }

    @Test
    void ignoresTableCheckConstraintWithoutWhitespace() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE TABLE appointment (
                    appointment_id bigint PRIMARY KEY,
                    valid_during tstzrange NOT NULL,
                    CHECK(NOT isempty(valid_during))
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonArray columns = result.modelDefinition()
                .getAsJsonArray("tables").get(0).getAsJsonObject()
                .getAsJsonArray("columns");
        assertEquals(2, columns.size());
    }

    @Test
    void usesSearchPathAndInfersPrimaryKeyForPostgresReferences() {
        DataModelDdlParser.ParseResult result = DataModelDdlParser.parse("postgresql", """
                CREATE SCHEMA IF NOT EXISTS clinical;
                SET search_path = clinical, public;
                CREATE TABLE organization (
                    organization_id bigint PRIMARY KEY
                );
                CREATE TABLE facility (
                    facility_id bigint PRIMARY KEY,
                    organization_id bigint NOT NULL REFERENCES organization ON DELETE CASCADE
                );
                """);

        assertTrue(result.valid(), () -> String.join(", ", result.errors()));
        JsonArray tables = result.modelDefinition().getAsJsonArray("tables");
        assertEquals("clinical", tables.get(0).getAsJsonObject().get("schema").getAsString());
        JsonObject references = tables.get(1).getAsJsonObject()
                .getAsJsonArray("foreign_keys").get(0).getAsJsonObject()
                .getAsJsonObject("references");
        assertEquals("clinical", references.get("schema").getAsString());
        assertEquals("[\"organization_id\"]", references.getAsJsonArray("columns").toString());
    }

    private static JsonObject column(JsonArray columns, String name) {
        for (var element : columns) {
            JsonObject column = element.getAsJsonObject();
            if (name.equals(column.get("name").getAsString())) {
                return column;
            }
        }
        throw new AssertionError("Column not found: " + name);
    }
}
