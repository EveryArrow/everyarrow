package com.everyarrow.utilities.templates.providers.postgres.procedures.upsert;

final class Template {
    private Template() { }
    static final String SQL = """
            CREATE OR REPLACE FUNCTION %s(p_data JSON) RETURNS JSON AS $$
            DECLARE
                v_rows JSON;
                v_count INT;
                v_affected INT;
                v_written JSONB;
                v_parent_deleted BOOLEAN;
            BEGIN
                v_rows := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
                v_count := json_array_length(v_rows);
                IF v_count > 1000 THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Maximum 1000 rows allowed.';
                END IF;
                IF v_rows IS NULL OR v_count = 0 THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'At least one record is required.';
                END IF;
                IF EXISTS (SELECT 1 FROM json_array_elements(v_rows) AS supplied(value)
                           WHERE json_typeof(supplied.value) IS DISTINCT FROM 'object' OR %s) THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Every record requires all non-null primary-key fields.';
                END IF;
                IF EXISTS (SELECT 1 FROM json_array_elements(v_rows) AS supplied(value),
                           LATERAL json_object_keys(supplied.value) AS fields(name)
                           WHERE fields.name NOT IN (%s)) THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Input contains an unsupported upsert field.';
                END IF;
                MERGE INTO %s AS target
                USING (SELECT supplied.value::jsonb AS changes,
                              jsonb_populate_record(NULL::%s, supplied.value::jsonb) AS row_data
                       FROM json_array_elements(v_rows) AS supplied(value)) AS incoming
                ON %s
                WHEN MATCHED %s THEN %s
                WHEN NOT MATCHED THEN INSERT (%s) VALUES (%s);
                %s
                %s
                RETURN json_build_object('status', 'success', 'message', 'Rows upserted successfully');
            END;
            $$ LANGUAGE plpgsql;
            """;
    static final String REJECT_SKIPPED_TARGETS = """
            GET DIAGNOSTICS v_affected = ROW_COUNT;
            IF v_affected <> v_count THEN
                RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Cannot upsert a soft-deleted record.';
            END IF;
            """;
    static final String CHECK_PARENTS = """
            SELECT COALESCE(jsonb_agg(to_jsonb(target)), '[]'::jsonb) INTO v_written
            FROM %s AS target
            JOIN (SELECT jsonb_populate_record(NULL::%s, supplied.value::jsonb) AS row_data
                  FROM json_array_elements(v_rows) AS supplied(value)) AS incoming ON %s;
            %s
            """;
}
