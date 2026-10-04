package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import com.everyarrow.utilities.templates.providers.postgres.procedures.insert.Template;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundryTemplateFailureContractTest {
    @Test
    void databaseErrorsAreNotConvertedIntoSuccessfulResultValues() {
        for (String sql : List.of(Template.getTemplate(), TemplateSelectOne.getTemplate(),
                TemplateSelectByOtherFK.getTemplate(), TemplateSelectByMany.getTemplate())) {
            assertFalse(sql.contains("WHEN OTHERS"));
            assertFalse(sql.contains("SQLERRM"));
            assertFalse(sql.contains("'status', 'error'"));
            assertFalse(sql.contains("'status','error'"));
        }
    }

    @Test
    void scalarForeignKeyTemplateDoesNotNestAggregates() {
        assertFalse(TemplateSelectByMany.getTemplate().contains("json_agg(json_agg("));
        assertTrue(TemplateSelectByMany.getTemplate().contains("SELECT json_agg(t) INTO result"));
    }

    @Test
    void requiredCompositeKeysAreValidatedAndQuotedWithoutChangingLegacyTemplateUse() {
        String sql = TemplateSelectOne.getTemplate(List.of("id", "owner's key"));
        assertTrue(sql.contains("p_data->>'id' IS NULL OR p_data->>'owner''s key' IS NULL"));
        assertTrue(sql.contains("json_typeof(p_data) IS DISTINCT FROM 'object'"));
        assertTrue(sql.contains("ERRCODE = '22023'"));
        assertFalse(sql.contains("@x:scalar(text=INPUT_VALIDATION)"));
        assertFalse(TemplateSelectOne.getTemplate().contains("@x:scalar(text=INPUT_VALIDATION)"));
        assertThrows(IllegalArgumentException.class, () -> TemplateSelectOne.getTemplate(List.of()));
    }

    @Test
    void insertBatchLimitRaisesInvalidParameterError() {
        assertTrue(Template.getTemplate().contains(
                "RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Maximum 1000 rows allowed.'"));
    }
}
