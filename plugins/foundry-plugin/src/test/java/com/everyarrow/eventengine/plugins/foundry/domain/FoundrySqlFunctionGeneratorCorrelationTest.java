package com.everyarrow.eventengine.plugins.foundry.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FoundrySqlFunctionGeneratorCorrelationTest {
    @Test
    void generatedUpdatePreservesExistingCorrelationWhenInputHasNoExecutionId() {
        String generated = """
                UPDATE orders
                SET name = x.name, perch_execution_id = x.perch_execution_id
                FROM json_to_recordset(v_data) AS x(name text, perch_execution_id uuid);
                """;

        String protectedSql = FoundrySqlFunctionGenerator.preserveCorrelationOnUpdate(generated, "orders");

        assertEquals("""
                UPDATE orders
                SET name = x.name, perch_execution_id = COALESCE(x.perch_execution_id, orders.perch_execution_id)
                FROM json_to_recordset(v_data) AS x(name text, perch_execution_id uuid);
                """, protectedSql);
    }
}
