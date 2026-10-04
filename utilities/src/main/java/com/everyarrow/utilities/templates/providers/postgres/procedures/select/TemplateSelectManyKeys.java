package com.everyarrow.utilities.templates.providers.postgres.procedures.select;

final class TemplateSelectManyKeys {
    private TemplateSelectManyKeys() { }
    static final String SQL = """
            CREATE OR REPLACE FUNCTION %s(params JSON) RETURNS JSON AS $$
            DECLARE
                v_ids JSONB;
                v_keys JSONB;
                v_requested INT;
                v_result JSON;
            BEGIN
                v_ids := params::jsonb->'ids';
                IF jsonb_typeof(v_ids) IS DISTINCT FROM 'array' THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'ids must be an array.';
                END IF;
                v_requested := jsonb_array_length(v_ids);
                IF v_requested < 1 OR v_requested > 10000 THEN
                    RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Expected between 1 and 10000 keys.';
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
                WITH requested AS MATERIALIZED (
                    SELECT supplied.value AS key_data, supplied.ordinality,
                           jsonb_populate_record(NULL::%s, supplied.value) AS row_data
                    FROM jsonb_array_elements(v_keys) WITH ORDINALITY AS supplied(value, ordinality)
                ), matched AS MATERIALIZED (
                    SELECT requested.ordinality, to_jsonb(target) AS row_data
                    FROM requested JOIN %s AS target ON %s
                    WHERE %s
                )
                SELECT json_build_object('requestedCount', v_requested,
                    'matchedCount', (SELECT count(*) FROM matched),
                    'rows', COALESCE((SELECT jsonb_agg(row_data ORDER BY ordinality) FROM matched), '[]'::jsonb),
                    'unmatchedKeys', COALESCE((SELECT jsonb_agg(key_data ORDER BY ordinality) FROM requested
                        WHERE NOT EXISTS (SELECT 1 FROM matched WHERE matched.ordinality = requested.ordinality)), '[]'::jsonb))
                INTO v_result;
                RETURN v_result;
            END;
            $$ LANGUAGE plpgsql;
            """;
}
