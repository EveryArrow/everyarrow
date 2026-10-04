package com.everyarrow.utilities.templates.providers.postgres.procedures.delete;

final class TemplateSoftDelete {
    private TemplateSoftDelete() { }
    static final String SQL = """
            CREATE OR REPLACE FUNCTION %s(p_data JSON) RETURNS JSON AS $$
            DECLARE v_parent %s%%ROWTYPE;
            BEGIN
                IF json_typeof(p_data) IS DISTINCT FROM 'object' OR %s THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'All non-null primary-key fields are required.';
                END IF;
                IF EXISTS (SELECT 1 FROM json_object_keys(p_data) AS fields(name) WHERE fields.name NOT IN (%s)) THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Delete request contains an unsupported field.';
                END IF;
                SELECT * INTO v_parent FROM %s AS target WHERE %s FOR UPDATE;
                IF NOT FOUND THEN
                    RETURN json_build_object('status','success','affectedCount',0);
                END IF;
                IF v_parent.%s THEN
                    RETURN json_build_object('status','success','affectedCount',0);
                END IF;
                %s
                UPDATE %s AS target SET %s = true, %s = CURRENT_TIMESTAMP WHERE %s;
                RETURN json_build_object('status','success','affectedCount',1);
            END;
            $$ LANGUAGE plpgsql;
            """;
    static final String CHILD_CHECK = """
            IF EXISTS (SELECT 1 FROM %s AS child WHERE %s AND %s) THEN
                RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = %s;
            END IF;
            """;
}
