/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import org.junit.jupiter.api.Test;
import com.everyarrow.utilities.db.MetadataUtils;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SelectTemplateParameterGeneratorTest {

    @Test
    void providerUsesCompleteKeyAndMetadataOrderRegardlessOfTypeMapOrder() {
        Map<String, String> firstTypes = new LinkedHashMap<>();
        firstTypes.put("tenant'id", "uuid");
        firstTypes.put("id", "bigint");
        Map<String, String> reversedTypes = new LinkedHashMap<>();
        reversedTypes.put("id", "bigint");
        reversedTypes.put("tenant'id", "uuid");
        List<String> columns = List.of("tenant'id", "id");
        String first = SelectProvider.generateSelectOne(
                new MetadataUtils.TableMetadata(columns, columns, firstTypes), "Orders", List.of());
        String second = SelectProvider.generateSelectOne(
                new MetadataUtils.TableMetadata(columns, columns, reversedTypes), "Orders", List.of());

        assertEquals(first, second);
        assertTrue(first.contains("CREATE OR REPLACE FUNCTION \"orders_select_one\""));
        assertTrue(first.contains("\"Orders\".\"tenant'id\" = (p_data->>'tenant''id')::uuid AND "
                + "\"Orders\".\"id\" = (p_data->>'id')::bigint"));
        assertTrue(first.contains("p_data->>'tenant''id' IS NULL OR p_data->>'id' IS NULL"));
        assertFalse(first.contains("@x:scalar"));
    }

    @Test
    void providerRejectsIncompleteMetadataInsteadOfDroppingKeyParts() {
        assertThrows(IllegalArgumentException.class, () -> SelectProvider.generateSelectOne(
                new MetadataUtils.TableMetadata(List.of("tenant", "id"), List.of("tenant", "id"),
                        Map.of("tenant", "uuid")), "orders", List.of()));
        assertThrows(IllegalArgumentException.class, () -> SelectProvider.generateSelectOne(
                new MetadataUtils.TableMetadata(List.of("id"), List.of(), Map.of("id", "integer")),
                "orders", List.of()));
    }

    @Test
    void quotesReservedAndHostileIdentifiers() {
        Map<String, String> substitutions =
                SelectTemplateParameterGenerator.generateSubstitutions(
                        "user\"; DROP TABLE audit; --",
                        List.of("select", "display\"name", "ignored"),
                        List.of("ignored"),
                        "select",
                        Map.of("select", "uuid"));

        assertEquals(
                "\"user\"\"; DROP TABLE audit; --\"",
                substitutions.get("TABLE_IDENTIFIER"));
        assertEquals(
                "\"user\"\"; drop table audit; --_select_one\"",
                substitutions.get("FUNCTION_IDENTIFIER"));
        assertEquals(
                "\"select\", \"display\"\"name\"",
                substitutions.get("COLUMN_NAMES"));
        assertEquals(
                "\"user\"\"; DROP TABLE audit; --\".\"select\""
                        + " = (p_data->>'select')::uuid",
                substitutions.get("WHERE_CLAUSE"));
    }

    @Test
    void escapesPrimaryKeyUsedAsJsonLiteral() {
        Map<String, String> substitutions =
                SelectTemplateParameterGenerator.generateSubstitutions(
                        "orders",
                        List.of("customer'id"),
                        List.of(),
                        "customer'id",
                        Map.of("customer'id", "bigint"));

        assertEquals(
                "\"orders\".\"customer'id\" = (p_data->>'customer''id')::bigint",
                substitutions.get("WHERE_CLAUSE"));
    }

    @Test
    void preservesPostgresCaseFoldingForGeneratedFunctionNames() {
        Map<String, String> substitutions =
                SelectTemplateParameterGenerator.generateSubstitutions(
                        "OrderLine",
                        List.of("Id"),
                        List.of(),
                        "Id",
                        Map.of("Id", "bigint"));

        assertEquals(
                "\"orderline_select_one\"",
                substitutions.get("FUNCTION_IDENTIFIER"));
        assertEquals(
                "\"OrderLine\".\"Id\" = (p_data->>'Id')::bigint",
                substitutions.get("WHERE_CLAUSE"));
    }

    @Test
    void rejectsMissingPrimaryKeyType() {
        assertThrows(
                IllegalArgumentException.class,
                () -> SelectTemplateParameterGenerator.generateSubstitutions(
                        "orders",
                        List.of("id"),
                        List.of(),
                        "id",
                        Map.of()));
    }
}
