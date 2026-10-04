package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

/** One statement obtains the page and count from the same PostgreSQL snapshot. */
final class TemplateSelectPage {
    private TemplateSelectPage() { }

    static String getTemplate() {
        return """
                CREATE OR REPLACE FUNCTION @x:scalar(text=FUNCTION_IDENTIFIER)(params JSON)
                RETURNS JSON AS $$
                <<page_request>>
                DECLARE
                    requested_page bigint := 1;
                    requested_size integer := 50;
                    result JSON;
                BEGIN
                    IF params IS NOT NULL AND json_typeof(params) IS DISTINCT FROM 'object' THEN
                        RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Filters must be a JSON object.';
                    END IF;
                    @x:scalar(text=REQUIRED_KEYS)
                    IF EXISTS (SELECT 1 FROM json_object_keys(COALESCE(params, '{}'::json)) AS supplied(key)
                               WHERE supplied.key NOT IN (@x:scalar(text=ALLOWED_KEYS))) THEN
                        RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Unknown page or filter parameter.';
                    END IF;
                    IF params::jsonb ? 'page' THEN
                        IF (params->>'page') IS NULL OR (params->>'page') !~ '^[1-9][0-9]*$' THEN
                            RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'page must be a positive integer.';
                        END IF;
                        page_request.requested_page := (params->>'page')::bigint;
                    END IF;
                    IF params::jsonb ? 'page_size' THEN
                        IF (params->>'page_size') IS NULL OR (params->>'page_size') !~ '^[1-9][0-9]*$' THEN
                            RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'page_size must be a positive integer.';
                        END IF;
                        page_request.requested_size := (params->>'page_size')::integer;
                        IF page_request.requested_size > 200 THEN
                            RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'page_size must not exceed 200.';
                        END IF;
                    END IF;
                    WITH filtered AS NOT MATERIALIZED (
                        SELECT @x:scalar(text=COLUMN_NAMES)
                        FROM @x:scalar(text=TABLE_IDENTIFIER) AS source_row
                        WHERE @x:scalar(text=FILTER_PREDICATES)
                    ), page_rows AS (
                        SELECT * FROM filtered
                        ORDER BY @x:scalar(text=PAGE_ORDER)
                        LIMIT page_request.requested_size OFFSET (page_request.requested_page - 1) * page_request.requested_size
                    ), totals AS (SELECT COUNT(*) AS total_items FROM filtered)
                    SELECT json_build_object(
                        'data', COALESCE((SELECT json_agg(page_rows ORDER BY @x:scalar(text=RESULT_ORDER)) FROM page_rows), '[]'::json),
                        'pagination', json_build_object(
                            'page', page_request.requested_page,
                            'page_size', page_request.requested_size,
                            'total_items', totals.total_items,
                            'total_pages', (totals.total_items / page_request.requested_size) + CASE WHEN totals.total_items % page_request.requested_size > 0 THEN 1 ELSE 0 END,
                            'has_previous', page_request.requested_page > 1,
                            'has_next', page_request.requested_page < (totals.total_items / page_request.requested_size) + CASE WHEN totals.total_items % page_request.requested_size > 0 THEN 1 ELSE 0 END
                        )) INTO result
                    FROM totals;
                    RETURN result;
                END;
                $$ LANGUAGE plpgsql;
                """;
    }
}
