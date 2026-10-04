package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

final class TemplateForeignKeyRead {
    private TemplateForeignKeyRead() { }

    static String getTemplate(boolean count) {
        String expression = count ? "json_build_object('count', COUNT(*))" : "COALESCE(json_agg(row_to_json(t)), '[]'::json)";
        return """
                CREATE OR REPLACE FUNCTION @x:scalar(text=FUNCTION_IDENTIFIER)(params JSON)
                RETURNS JSON AS $$
                DECLARE result JSON;
                BEGIN
                    @x:scalar(text=REQUIRED_KEYS)
                    SELECT %s INTO result FROM (
                        SELECT @x:scalar(text=COLUMN_NAMES)
                        FROM @x:scalar(text=TABLE_IDENTIFIER)
                        WHERE @x:scalar(text=FK_PREDICATE)
                          AND @x:scalar(text=ACTIVE_PREDICATE)
                    ) t;
                    RETURN result;
                END;
                $$ LANGUAGE plpgsql;
                """.formatted(expression);
    }
}
