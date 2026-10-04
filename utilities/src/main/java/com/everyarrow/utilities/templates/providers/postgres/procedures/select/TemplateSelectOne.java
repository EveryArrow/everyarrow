/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

import java.util.List;
import java.util.stream.Collectors;

public class TemplateSelectOne {

    final String template = """
    CREATE OR REPLACE FUNCTION @x:scalar(text=FUNCTION_IDENTIFIER)(p_data JSON)
       RETURNS JSON AS $$
    DECLARE
       result JSON;
    BEGIN
       @x:scalar(text=INPUT_VALIDATION)
       SELECT row_to_json(t) INTO result
       FROM (
           SELECT @x:scalar(text=COLUMN_NAMES)
           FROM @x:scalar(text=TABLE_IDENTIFIER)
           WHERE @x:scalar(text=WHERE_CLAUSE)
       ) t;
       RETURN result;
    END;
    $$ LANGUAGE plpgsql;
    """;

    public static String getTemplate() {
        return new TemplateSelectOne().template.replace("@x:scalar(text=INPUT_VALIDATION)", "");
    }

    /** Renders input validation for consumers whose metadata supplies the complete primary key. */
    public static String getTemplate(List<String> primaryKeys) {
        if (primaryKeys == null || primaryKeys.isEmpty()) {
            throw new IllegalArgumentException("At least one primary-key field is required");
        }
        String missingKey = primaryKeys.stream()
                .map(key -> "p_data->>" + PostgresSelectIdentifiers.quoteJsonKey(key) + " IS NULL")
                .collect(Collectors.joining(" OR "));
        String validation = """
                IF json_typeof(p_data) IS DISTINCT FROM 'object' OR %s THEN
                   RAISE EXCEPTION USING ERRCODE = '22023',
                      MESSAGE = 'Input requires all non-null primary-key fields.';
                END IF;
                """.formatted(missingKey).strip();
        return new TemplateSelectOne().template.replace("@x:scalar(text=INPUT_VALIDATION)", validation);
    }
}
