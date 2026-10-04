package com.everyarrow.utilities.templates.providers.postgres.procedures.update;

final class TemplatePatchUpdate {
    private TemplatePatchUpdate() { }
    static final String SQL = """
                CREATE OR REPLACE FUNCTION %s(p_data JSON)
                   RETURNS JSON AS $$
                DECLARE
                   v_data JSON;
                   v_count INT;
                   v_deleted BOOLEAN;
                   v_written JSONB;
                   v_parent_deleted BOOLEAN;
                BEGIN
                   v_data := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
                   SELECT json_array_length(v_data) INTO v_count;
                   IF v_count > 10 THEN
                      RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Maximum 10 rows allowed.';
                   END IF;
                   IF v_data IS NULL OR v_count = 0 OR EXISTS (
                      SELECT 1 FROM json_array_elements(v_data) AS supplied(value)
                      WHERE json_typeof(supplied.value) IS DISTINCT FROM 'object' OR %s
                   ) THEN
                      RAISE EXCEPTION USING ERRCODE = '22023',
                         MESSAGE = 'Every record requires all non-null primary-key fields.';
                   END IF;
                   IF EXISTS (
                      SELECT 1 FROM json_array_elements(v_data) AS supplied(value),
                           LATERAL json_object_keys(supplied.value) AS fields(name)
                      WHERE fields.name NOT IN (%s)
                   ) THEN
                      RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Input contains an unsupported update field.';
                   END IF;

                   %s

                   WITH patch AS (
                      SELECT supplied.value::jsonb AS changes,
                             jsonb_populate_record(NULL::%s, supplied.value::jsonb) AS row_data
                      FROM json_array_elements(v_data) AS supplied(value)
                   ), written AS (
                   UPDATE %s AS target
                   SET %s
                   FROM patch
                   WHERE %s RETURNING target.*)
                   SELECT COALESCE(jsonb_agg(to_jsonb(written)), '[]'::jsonb) INTO v_written FROM written;
                   %s

                   RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
                END;
                $$ LANGUAGE plpgsql;
                """;

    static final String CHECK_ACTIVE_TARGETS = """
            FOR v_deleted IN
                SELECT target.%s
                FROM %s AS target
                JOIN (
                    SELECT jsonb_populate_record(NULL::%s, supplied.value::jsonb) AS row_data
                    FROM json_array_elements(v_data) AS supplied(value)
                ) AS patch ON %s
                ORDER BY %s
                FOR UPDATE OF target
            LOOP
                IF v_deleted THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Cannot update a soft-deleted record.';
                END IF;
            END LOOP;
            """;
}
