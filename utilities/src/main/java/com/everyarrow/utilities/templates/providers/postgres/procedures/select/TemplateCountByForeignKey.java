package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

final class TemplateCountByForeignKey {
    private TemplateCountByForeignKey() { }

    static String getTemplate() {
        return """
                CREATE OR REPLACE FUNCTION @x:scalar(text=FUNCTION_IDENTIFIER)(params JSON)
                   RETURNS JSON AS $$
                DECLARE
                   result_count BIGINT;
                   p_fk @x:scalar(text=FK_TYPE);
                   fk_name TEXT := @x:scalar(text=FK_JSON_KEY);
                BEGIN
                   p_fk := (params->>fk_name)::@x:scalar(text=FK_TYPE);
                   SELECT COUNT(*) INTO result_count
                   FROM @x:scalar(text=TABLE_IDENTIFIER)
                   WHERE @x:scalar(text=TABLE_IDENTIFIER).@x:scalar(text=FK_IDENTIFIER) = p_fk
                     AND @x:scalar(text=ACTIVE_PREDICATE);
                   RETURN json_build_object('count', result_count);
                END;
                $$ LANGUAGE plpgsql;
                """;
    }
}
