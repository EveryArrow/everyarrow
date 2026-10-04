/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates.providers.postgres.procedures.insert;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InsertTemplateParameterGeneratorTest {

    @Test
    void excludesDatabaseOwnedColumnsFromInsertContract() {
        Map<String, String> substitutions = InsertTemplateParameterGenerator.generateSubstitutions(
                "campaign",
                List.of("id", "name", "created_at", "computed_score", "identity_code"),
                Map.of(
                        "id", "integer",
                        "name", "text",
                        "created_at", "timestamptz",
                        "computed_score", "numeric",
                        "identity_code", "bigint"),
                Map.of(
                        "id", "nextval('campaign_id_seq'::regclass)",
                        "created_at", "now()"),
                Set.of("computed_score"),
                Set.of("identity_code"));

        assertEquals("\"campaign\"", substitutions.get("TABLE_IDENTIFIER"));
        assertEquals("\"name\", \"created_at\"", substitutions.get("COLUMN_NAMES"));
        assertEquals(
                "x.\"name\", CASE WHEN supplied.value::jsonb ? 'created_at' "
                        + "THEN x.\"created_at\" ELSE (now())::timestamptz END",
                substitutions.get("COLUMN_SELECT_VALUES"));
        assertEquals("\"name\" text, \"created_at\" timestamptz", substitutions.get("COLUMN_TYPES"));
    }

    @Test
    void defaultPresenceCheckQuotesJsonKeysSeparatelyFromIdentifiers() throws Exception {
        Map<String, String> substitutions = InsertTemplateParameterGenerator.generateSubstitutions(
                "items", List.of("owner's value"), Map.of("owner's value", "text"),
                Map.of("owner's value", "'default'::text"), Set.of(), Set.of());
        assertEquals("CASE WHEN supplied.value::jsonb ? 'owner''s value' "
                        + "THEN x.\"owner's value\" ELSE ('default'::text)::text END",
                substitutions.get("COLUMN_SELECT_VALUES"));
        String sql = new com.everyarrow.utilities.templates.TemplateProcessor.Builder()
                .addText(Template.getTemplate()).addScalars(substitutions).build().resolve();
        assertTrue(sql.contains("json_array_elements(v_rows) AS supplied(value)"));
        assertTrue(sql.contains("CROSS JOIN LATERAL json_to_record(supplied.value) AS x("));
    }

    @Test
    void preservesExplicitColumnsWhenNoDatabaseOwnedMetadataIsPresent() {
        Map<String, String> substitutions = InsertTemplateParameterGenerator.generateSubstitutions(
                "campaign",
                List.of("id", "name"),
                Map.of("id", "integer", "name", "text"));

        assertEquals("\"id\", \"name\"", substitutions.get("COLUMN_NAMES"));
        assertEquals("x.\"id\", x.\"name\"", substitutions.get("COLUMN_SELECT_VALUES"));
        assertEquals("\"id\" integer, \"name\" text", substitutions.get("COLUMN_TYPES"));
    }

    @Test
    void quotesReservedIdentifiersSeparatelyFromFunctionName() {
        Map<String, String> substitutions = InsertTemplateParameterGenerator.generateSubstitutions(
                "user",
                List.of("id", "user_type"),
                Map.of("id", "integer", "user_type", "text"));

        assertEquals("user", substitutions.get("TABLE_NAME"));
        assertEquals("\"user\"", substitutions.get("TABLE_IDENTIFIER"));
        assertEquals("\"id\", \"user_type\"", substitutions.get("COLUMN_NAMES"));
        assertEquals("x.\"id\", x.\"user_type\"", substitutions.get("COLUMN_SELECT_VALUES"));
    }
}
