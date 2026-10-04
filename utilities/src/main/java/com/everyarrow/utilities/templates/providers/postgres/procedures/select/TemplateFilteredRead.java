/*
 * Copyright (c) 2026 EveryArrow, Inc.
 * Licensed under the Apache License, Version 2.0.
 */
package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

/** PostgreSQL read templates sharing one metadata-generated optional-filter contract. */
final class TemplateFilteredRead {
    private TemplateFilteredRead() {
    }

    private static final String HEADER = """
            CREATE OR REPLACE FUNCTION @x:scalar(text=FUNCTION_IDENTIFIER)(params JSON)
               RETURNS JSON AS $$
            DECLARE
               result JSON;
            BEGIN
               IF params IS NOT NULL AND json_typeof(params) IS DISTINCT FROM 'object' THEN
                  RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Filters must be a JSON object.';
               END IF;
            """;

    private static final String FOOTER = """
               RETURN result;
            END;
            $$ LANGUAGE plpgsql;
            """;

    static String selectAll() {
        return HEADER + """
                   SELECT COALESCE(json_agg(row_to_json(filtered)), '[]'::json) INTO result
                   FROM (
                       SELECT @x:scalar(text=COLUMN_NAMES)
                       FROM @x:scalar(text=TABLE_IDENTIFIER) AS source_row
                       WHERE @x:scalar(text=FILTER_PREDICATES)
                   ) AS filtered;
                """ + FOOTER;
    }

    static String count() {
        return HEADER + """
                   SELECT json_build_object('count', COUNT(*)) INTO result
                   FROM @x:scalar(text=TABLE_IDENTIFIER) AS source_row
                   WHERE @x:scalar(text=FILTER_PREDICATES);
                """ + FOOTER;
    }

    static String exists() {
        return HEADER + """
                   IF NOT (@x:scalar(text=HAS_FILTER)) THEN
                      RETURN json_build_object('exists', false);
                   END IF;
                   SELECT json_build_object('exists', EXISTS(
                       SELECT 1 FROM @x:scalar(text=TABLE_IDENTIFIER) AS source_row
                       WHERE @x:scalar(text=FILTER_PREDICATES)
                   )) INTO result;
                """ + FOOTER;
    }
}
