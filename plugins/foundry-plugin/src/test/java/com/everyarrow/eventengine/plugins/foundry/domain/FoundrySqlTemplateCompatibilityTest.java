package com.everyarrow.eventengine.plugins.foundry.domain;

import com.everyarrow.utilities.db.MetadataUtils;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundrySqlTemplateCompatibilityTest {
    private static final MetadataUtils.TableMetadata METADATA = new MetadataUtils.TableMetadata(
            List.of("id", "company_id", "primary"),
            List.of("id"),
            Map.of("id", "uuid", "company_id", "bigint", "primary", "boolean"),
            Map.of());

    @Test
    void selectOneUsesCurrentUtilitiesTemplateIdentifiers() {
        String sql = FoundrySqlFunctionGenerator.generateSelectOne(METADATA, "opportunity");

        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION \"opportunity_select_one\"(p_data JSON)"));
        assertTrue(sql.contains("FROM \"opportunity\""));
        assertTrue(sql.contains("\"opportunity\".\"id\" = (p_data->>'id')::uuid"));
        assertFalse(sql.contains("@x:"));
    }

    @Test
    void selectByForeignKeyUsesCurrentUtilitiesTemplateIdentifiers() {
        String sql = FoundrySqlFunctionGenerator.renderSelectByForeignKey(
                METADATA,
                "opportunity",
                "company_id");

        assertTrue(sql.contains("CREATE OR REPLACE FUNCTION \"opportunity_select_by_company_id\"(params JSON)"));
        assertTrue(sql.contains("IF params->>'filter.company_id' IS NULL"));
        assertTrue(sql.contains("FROM \"opportunity\""));
        assertTrue(sql.contains("WHERE source_row.\"company_id\" = (params->>'filter.company_id')::bigint"));
        assertFalse(sql.contains("@x:"));
    }

    @Test
    void unresolvedTemplateMarkersFailBeforeDatabaseExecution() {
        assertThrows(
                IllegalStateException.class,
                () -> FoundrySqlFunctionGenerator.validateResolvedSql(
                        "CREATE OR REPLACE FUNCTION @x:scalar(text=FUNCTION_IDENTIFIER)() RETURNS void",
                        "contact",
                        "opportunity"));
    }
}
