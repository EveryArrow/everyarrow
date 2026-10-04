\set ON_ERROR_STOP on

BEGIN;

ALTER TABLE IF EXISTS perch.instrument_execution
    ADD COLUMN IF NOT EXISTS traffic_classification varchar(32);

UPDATE perch.instrument_execution
SET traffic_classification = 'unclassified'
WHERE traffic_classification IS NULL;

ALTER TABLE perch.instrument_execution
    ALTER COLUMN traffic_classification SET DEFAULT 'unclassified',
    ALTER COLUMN traffic_classification SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'perch.instrument_execution'::regclass
          AND conname = 'instrument_execution_traffic_classification_check'
    ) THEN
        ALTER TABLE perch.instrument_execution
            ADD CONSTRAINT instrument_execution_traffic_classification_check
            CHECK (traffic_classification IN (
                'customer_workload',
                'platform_internal',
                'unclassified'
            ));
    END IF;
END
$$;

ALTER TABLE IF EXISTS perch.delete_instrument_execution
    ADD COLUMN IF NOT EXISTS traffic_classification varchar(32)
    DEFAULT 'unclassified' NOT NULL;

CREATE INDEX IF NOT EXISTS instrument_execution_customer_traffic_start_idx
    ON perch.instrument_execution (customer_id, traffic_classification, start_time DESC);

CREATE OR REPLACE FUNCTION perch.start_group(params json) RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    var_group_id uuid := (params->>'group_id')::uuid;
    var_start_time timestamp without time zone := localtimestamp;
    var_runtime_env varchar := trim(params->>'runtime_env');
    var_custom_json_object jsonb;
    var_traffic_classification varchar := lower(coalesce(NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    var_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    var_user_id uuid := NULLIF(NULLIF(trim(COALESCE(
        params->>'principal_id',
        params->>'user_id',
        params->'custom_json_object'->'actor'->>'principal_id',
        params->'custom_json_object'->'actor'->>'user_id'
    )), ''), 'null')::uuid;
    var_enabled boolean;
    var_group_execution_id uuid;
BEGIN
    IF var_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification.';
    END IF;

    var_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object' THEN (params->'custom_json_object')::jsonb
        WHEN nullif(params->>'custom_json_object', '') IS NOT NULL THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT iu.enabled INTO var_enabled
    FROM perch.instrument_unit iu
    WHERE iu.id = var_group_id AND lower(iu.type) = 'g';

    IF var_enabled IS NULL THEN
        RAISE EXCEPTION 'No group found with specified id.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Group is not enabled.';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object,
        customer_id, user_id, traffic_classification
    ) VALUES (
        var_group_id, var_start_time, var_runtime_env, var_custom_json_object,
        var_customer_id, var_user_id, var_traffic_classification
    ) RETURNING id INTO var_group_execution_id;

    RETURN json_build_object('group_execution_id', var_group_execution_id);
END
$$;

CREATE OR REPLACE FUNCTION perch.start_job(params json) RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    var_job_id uuid := (params->>'job_id')::uuid;
    var_start_time timestamp without time zone := localtimestamp;
    var_runtime_env varchar := trim(params->>'runtime_env');
    var_custom_json_object jsonb;
    var_traffic_classification varchar := lower(coalesce(NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    var_parent_id uuid := NULLIF(NULLIF(trim(params->>'parent_id'), ''), 'null')::uuid;
    var_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    var_user_id uuid := NULLIF(NULLIF(trim(COALESCE(
        params->>'principal_id',
        params->>'user_id',
        params->'custom_json_object'->'actor'->>'principal_id',
        params->'custom_json_object'->'actor'->>'user_id'
    )), ''), 'null')::uuid;
    var_enabled boolean;
    var_job_execution_id uuid;
BEGIN
    IF var_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification.';
    END IF;

    var_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object' THEN (params->'custom_json_object')::jsonb
        WHEN nullif(params->>'custom_json_object', '') IS NOT NULL THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT iu.enabled INTO var_enabled
    FROM perch.instrument_unit iu
    WHERE iu.id = var_job_id AND lower(iu.type) = 'j';

    IF var_enabled IS NULL THEN
        RAISE EXCEPTION 'No job found with specified id.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Job is not enabled.';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object,
        parent_id, customer_id, user_id, traffic_classification
    ) VALUES (
        var_job_id, var_start_time, var_runtime_env, var_custom_json_object,
        var_parent_id, var_customer_id, var_user_id, var_traffic_classification
    ) RETURNING id INTO var_job_execution_id;

    RETURN json_build_object(
        'job_execution_id', var_job_execution_id,
        'start_time', var_start_time
    );
END
$$;

CREATE OR REPLACE FUNCTION perch.start_task(params json) RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    var_task_id uuid := (params->>'task_id')::uuid;
    var_start_time timestamp without time zone := localtimestamp;
    var_runtime_env varchar := trim(params->>'runtime_env');
    var_custom_json_object jsonb;
    var_traffic_classification varchar := lower(coalesce(NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    var_parent_id uuid := NULLIF(NULLIF(trim(params->>'parent_id'), ''), 'null')::uuid;
    var_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    var_user_id uuid := NULLIF(NULLIF(trim(COALESCE(
        params->>'principal_id',
        params->>'user_id',
        params->'custom_json_object'->'actor'->>'principal_id',
        params->'custom_json_object'->'actor'->>'user_id'
    )), ''), 'null')::uuid;
    var_enabled boolean;
    var_task_execution_id uuid;
BEGIN
    IF var_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification.';
    END IF;

    var_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object' THEN (params->'custom_json_object')::jsonb
        WHEN nullif(params->>'custom_json_object', '') IS NOT NULL THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT iu.enabled INTO var_enabled
    FROM perch.instrument_unit iu
    WHERE iu.id = var_task_id AND lower(iu.type) = 't';

    IF var_enabled IS NULL THEN
        RAISE EXCEPTION 'No task found with specified id.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Task is not enabled.';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object,
        parent_id, customer_id, user_id, traffic_classification
    ) VALUES (
        var_task_id, var_start_time, var_runtime_env, var_custom_json_object,
        var_parent_id, var_customer_id, var_user_id, var_traffic_classification
    ) RETURNING id INTO var_task_execution_id;

    RETURN json_build_object('task_execution_id', var_task_execution_id);
END
$$;

CREATE OR REPLACE FUNCTION perch.get_job_executions_count(params json) RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    var_application_name varchar := params->>'application_name';
    var_system_name varchar := params->>'system_name';
    var_start_time timestamp without time zone := (params->>'start_time')::timestamp;
    var_end_time timestamp without time zone := (params->>'end_time')::timestamp;
    var_environment varchar := trim(params->>'environment');
    var_hide_internal_traffic boolean := coalesce(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    var_data json;
BEGIN
    SELECT count(ie.id) INTO var_data
    FROM perch.instrument_unit iu
    JOIN perch.instrument_execution ie ON iu.id = ie.instrument_unit_id
    JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.type = 'j'
      AND iu.customer_id = (params->>'customer_id')::uuid
      AND (var_environment IS NULL OR lower(e.name) = lower(var_environment))
      AND (var_application_name IS NULL OR iu.application_name = var_application_name)
      AND (var_system_name IS NULL OR iu.system_name = var_system_name)
      AND (var_start_time IS NULL OR ie.start_time >= var_start_time)
      AND (var_end_time IS NULL OR ie.end_time <= var_end_time)
      AND (NOT var_hide_internal_traffic OR ie.traffic_classification <> 'platform_internal');

    RETURN coalesce(var_data, '0'::json);
END
$$;

CREATE OR REPLACE FUNCTION perch.get_jobs_success_rate(params json) RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    var_application_name varchar := params->>'application_name';
    var_system_name varchar := params->>'system_name';
    var_start_time timestamp without time zone := (params->>'start_time')::timestamp;
    var_end_time timestamp without time zone := (params->>'end_time')::timestamp;
    var_environment varchar := trim(params->>'environment');
    var_hide_internal_traffic boolean := coalesce(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    var_data json;
    var_exception_count integer;
    var_execution_count integer;
BEGIN
    SELECT count(ie.exception), count(ie.id)
    INTO var_exception_count, var_execution_count
    FROM perch.instrument_unit iu
    JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
    JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.type = 'j'
      AND iu.customer_id = (params->>'customer_id')::uuid
      AND (var_environment IS NULL OR lower(e.name) = lower(var_environment))
      AND (var_application_name IS NULL OR iu.application_name = var_application_name)
      AND (var_system_name IS NULL OR iu.system_name = var_system_name)
      AND (var_start_time IS NULL OR ie.start_time >= var_start_time)
      AND (var_end_time IS NULL OR ie.end_time <= var_end_time)
      AND (NOT var_hide_internal_traffic OR ie.traffic_classification <> 'platform_internal');

    IF var_execution_count = 0 THEN
        var_data := 0;
    ELSE
        var_data := (1.0 - (var_exception_count::decimal / var_execution_count::decimal)) * 100;
    END IF;

    RETURN coalesce(var_data, '0'::json);
END
$$;

CREATE OR REPLACE FUNCTION perch.get_latest_job_executions(params json) RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    var_application_name varchar := params->>'application_name';
    var_system_name varchar := params->>'system_name';
    var_environment varchar := trim(params->>'environment');
    var_start_time timestamp without time zone := (params->>'start_time')::timestamp;
    var_end_time timestamp without time zone := (params->>'end_time')::timestamp;
    var_hide_internal_traffic boolean := coalesce(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    var_latest_executions_limit integer := 10;
    var_data json;
BEGIN
    WITH jobs AS (
        SELECT
            iu.name,
            iu.application_name,
            iu.system_name,
            ie.id AS execution_id,
            iu.id AS job_id,
            row_number() OVER (
                PARTITION BY iu.name, iu.application_name, iu.system_name
                ORDER BY ie.start_time DESC
            ) AS row_num
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        JOIN perch.environment e ON iu.environment_id = e.id
        WHERE iu.type = 'j'
          AND iu.customer_id = (params->>'customer_id')::uuid
          AND (var_environment IS NULL OR lower(e.name) = lower(var_environment))
          AND (var_application_name IS NULL OR iu.application_name = var_application_name)
          AND (var_system_name IS NULL OR iu.system_name = var_system_name)
          AND (var_start_time IS NULL OR ie.start_time >= var_start_time)
          AND (var_end_time IS NULL OR ie.start_time <= var_end_time)
          AND (NOT var_hide_internal_traffic OR ie.traffic_classification <> 'platform_internal')
    ),
    latest_executions AS (
        SELECT * FROM jobs WHERE row_num <= var_latest_executions_limit
    ),
    execution_statistics AS (
        SELECT
            le.name,
            le.application_name,
            le.system_name,
            iej.exception,
            iej.start_time AS start_at,
            le.row_num,
            nullif(iej.custom_json_object->'statistics', '{}'::jsonb) AS statistics
        FROM latest_executions le
        LEFT JOIN perch.instrument_execution iej ON le.execution_id = iej.id
        LEFT JOIN perch.instrument_unit iut ON iut.parent_id = le.job_id
        LEFT JOIN perch.instrument_execution iet ON iet.instrument_unit_id = iut.id
        GROUP BY le.name, le.application_name, le.system_name,
            iej.id, iej.exception, iej.start_time, iej.custom_json_object, le.row_num
    ),
    aggregated_statistics AS (
        SELECT json_build_object(
            'job', js.name,
            'application', js.application_name,
            'system', js.system_name,
            'executions', json_agg(json_build_object(
                'execution_number', js.row_num,
                'successful', js.exception IS NULL,
                'exception', js.exception,
                'start_at', js.start_at,
                'statistics', js.statistics
            ))
        ) AS aggregated_statistics
        FROM execution_statistics js
        GROUP BY js.name, js.application_name, js.system_name
    )
    SELECT json_agg(result.aggregated_statistics)
    INTO var_data
    FROM aggregated_statistics result;

    RETURN coalesce(var_data, '[]'::json);
END
$$;

COMMIT;
