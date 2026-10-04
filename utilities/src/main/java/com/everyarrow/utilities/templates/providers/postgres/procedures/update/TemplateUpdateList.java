package com.everyarrow.utilities.templates.providers.postgres.procedures.update;

final class TemplateUpdateList {
    private TemplateUpdateList() { }
    static final String SQL = """
            CREATE OR REPLACE FUNCTION %s(p_data JSON) RETURNS JSON AS $$
            DECLARE
                v_ids JSONB;
                v_keys JSONB;
                v_changes JSONB;
                v_requested INT;
                v_result JSON;
                v_written JSONB;
                v_parent_deleted BOOLEAN;
            BEGIN
                v_ids := p_data::jsonb->'ids';
                IF jsonb_typeof(v_ids) IS DISTINCT FROM 'array' THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'ids must be an array.';
                END IF;
                v_requested := jsonb_array_length(v_ids);
                IF v_requested = 0 OR v_requested > 10000 THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Expected 1 to 10000 keys.';
                END IF;
                SELECT jsonb_agg(%s ORDER BY supplied.ordinality) INTO v_keys
                FROM jsonb_array_elements(v_ids) WITH ORDINALITY AS supplied(value, ordinality);
                IF EXISTS (SELECT 1 FROM jsonb_array_elements(v_keys) AS supplied(value)
                           WHERE jsonb_typeof(supplied.value) IS DISTINCT FROM 'object' OR %s) THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Every key requires all non-null primary-key fields.';
                END IF;
                IF EXISTS (SELECT 1 FROM jsonb_array_elements(v_keys) AS supplied(value),
                           LATERAL jsonb_object_keys(supplied.value) AS fields(name) WHERE fields.name NOT IN (%s)) THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Key contains an unsupported field.';
                END IF;
                WITH typed AS (SELECT jsonb_populate_record(NULL::%s, supplied.value) AS row_data, supplied.ordinality
                               FROM jsonb_array_elements(v_keys) WITH ORDINALITY AS supplied(value, ordinality))
                SELECT jsonb_agg(%s ORDER BY typed.ordinality) INTO v_keys FROM typed;
                IF (SELECT count(DISTINCT value) FROM jsonb_array_elements(v_keys)) <> v_requested THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Duplicate keys are not allowed.';
                END IF;
                v_changes := p_data::jsonb->'changes';
                IF jsonb_typeof(v_changes) IS DISTINCT FROM 'object' OR v_changes = '{}'::jsonb THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'changes must contain at least one field.';
                END IF;
                IF EXISTS (SELECT 1 FROM jsonb_object_keys(v_changes) AS fields(name) WHERE fields.name NOT IN (%s)) THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'changes contains an unsupported field.';
                END IF;
                WITH requested AS MATERIALIZED (
                    SELECT supplied.value AS key_data, supplied.ordinality,
                           jsonb_populate_record(NULL::%s, supplied.value) AS row_data
                    FROM jsonb_array_elements(v_keys) WITH ORDINALITY AS supplied(value, ordinality)
                ), patch AS (SELECT v_changes AS changes, jsonb_populate_record(NULL::%s, v_changes) AS row_data),
                updated AS (
                    UPDATE %s AS target SET %s FROM requested, patch
                    WHERE %s AND %s
                    RETURNING %s AS key_data, to_jsonb(target) AS row_data
                )
                SELECT json_build_object('status', 'success', 'requestedCount', v_requested, 'affectedCount', (SELECT count(*) FROM updated),
                    'unmatchedKeys', COALESCE((SELECT jsonb_agg(requested.key_data ORDER BY requested.ordinality)
                        FROM requested WHERE NOT EXISTS (SELECT 1 FROM updated WHERE updated.key_data = requested.key_data)), '[]'::jsonb))
                , COALESCE((SELECT jsonb_agg(updated.row_data) FROM updated), '[]'::jsonb)
                INTO v_result, v_written;
                %s
                RETURN v_result;
            END;
            $$ LANGUAGE plpgsql;
            """;
}
