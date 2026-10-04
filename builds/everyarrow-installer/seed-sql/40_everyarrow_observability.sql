-- Canonical Operations telemetry vocabulary and query contract.
--
-- This file is applied both as the final fresh-install seed and as an ordered
-- migration for existing Docker installations. Keep the two paths pointed at
-- this file; do not copy these definitions into run-only repair SQL.

UPDATE perch.instrument_unit
SET application_name = CASE
        WHEN lower(trim(application_name)) IN ('tap', 'tap runner', 'dittoe runner')
            THEN 'DITTOE'
        WHEN lower(trim(application_name)) IN ('tap controller', 'dittoe-swarm-controller')
            THEN 'DITTOE Swarm'
        ELSE application_name
    END,
    system_name = CASE
        WHEN lower(trim(system_name)) IN ('tap', 'swarm-controller')
            THEN 'EveryArrow'
        ELSE system_name
    END
WHERE lower(trim(application_name)) IN (
        'tap', 'tap runner', 'dittoe runner', 'tap controller', 'dittoe-swarm-controller'
    )
   OR lower(trim(system_name)) IN ('tap', 'swarm-controller');

UPDATE console.wizard
SET config = replace(
        config::text,
        '["EQB", "TAP", "Perch"]',
        '["DITTOE", "DITTOE Swarm", "Perch"]'
    )::json
WHERE config::text LIKE '%["EQB", "TAP", "Perch"]%';

CREATE OR REPLACE FUNCTION perch.matches_operations_workload(
    unit_type character,
    application_name character varying,
    workload_category character varying
) RETURNS boolean
LANGUAGE plpgsql
IMMUTABLE
AS $function$
DECLARE
    v_category varchar := NULLIF(lower(trim(workload_category)), '');
    v_application varchar := lower(trim(application_name));
BEGIN
    IF v_category IS NULL THEN
        RETURN lower(unit_type) = 'j';
    END IF;

    IF v_category = 'web_service' THEN
        RETURN lower(unit_type) = 'j';
    END IF;

    IF v_category = 'data_pipeline' THEN
        RETURN lower(unit_type) = 't'
           AND v_application IN ('dittoe', 'dittoe runner', 'tap', 'tap runner');
    END IF;

    RAISE EXCEPTION 'Unsupported Perch workload_category: %', workload_category;
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_job_executions_count(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_application_name varchar := params->>'application_name';
    v_system_name varchar := params->>'system_name';
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_workload_category varchar := params->>'workload_category';
    v_data json;
BEGIN
    SELECT count(execution.id)
    INTO v_data
    FROM perch.instrument_unit unit_row
    JOIN perch.instrument_execution execution ON execution.instrument_unit_id = unit_row.id
    JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
    WHERE perch.matches_operations_workload(
              unit_row.type,
              unit_row.application_name,
              v_workload_category
          )
      AND unit_row.customer_id = (params->>'customer_id')::uuid
      AND (v_project_id IS NULL OR execution.project_id = v_project_id)
      AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
      AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
      AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
      AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
      AND (v_end_time IS NULL OR execution.end_time <= v_end_time)
      AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal');

    RETURN COALESCE(v_data, '0'::json);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_jobs_success_rate(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_application_name varchar := params->>'application_name';
    v_system_name varchar := params->>'system_name';
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_workload_category varchar := params->>'workload_category';
    v_exception_count integer;
    v_execution_count integer;
BEGIN
    SELECT count(execution.exception), count(execution.id)
    INTO v_exception_count, v_execution_count
    FROM perch.instrument_unit unit_row
    JOIN perch.instrument_execution execution ON execution.instrument_unit_id = unit_row.id
    JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
    WHERE perch.matches_operations_workload(
              unit_row.type,
              unit_row.application_name,
              v_workload_category
          )
      AND unit_row.customer_id = (params->>'customer_id')::uuid
      AND (v_project_id IS NULL OR execution.project_id = v_project_id)
      AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
      AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
      AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
      AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
      AND (v_end_time IS NULL OR execution.end_time <= v_end_time)
      AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal');

    IF v_execution_count = 0 THEN
        RETURN to_json(0);
    END IF;
    RETURN ((1.0 - (v_exception_count::decimal / v_execution_count::decimal)) * 100)::text::json;
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_latest_job_executions(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_application_name varchar := params->>'application_name';
    v_system_name varchar := params->>'system_name';
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_workload_category varchar := params->>'workload_category';
    v_latest_executions_limit integer := 10;
    v_data json;
BEGIN
    WITH jobs AS (
        SELECT unit_row.name,
               unit_row.application_name,
               unit_row.system_name,
               execution.id AS execution_id,
               unit_row.id AS job_id,
               row_number() OVER (
                   PARTITION BY unit_row.name, unit_row.application_name, unit_row.system_name
                   ORDER BY execution.start_time DESC
               ) AS row_num
        FROM perch.instrument_unit unit_row
        JOIN perch.instrument_execution execution ON execution.instrument_unit_id = unit_row.id
        JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
        WHERE perch.matches_operations_workload(
                  unit_row.type,
                  unit_row.application_name,
                  v_workload_category
              )
          AND unit_row.customer_id = (params->>'customer_id')::uuid
          AND (v_project_id IS NULL OR execution.project_id = v_project_id)
          AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
          AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
          AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
    ), latest_executions AS (
        SELECT * FROM jobs WHERE row_num <= v_latest_executions_limit
    ), execution_statistics AS (
        SELECT latest.name,
               latest.application_name,
               latest.system_name,
               job_execution.exception,
               job_execution.start_time AS start_at,
               latest.row_num,
               NULLIF(job_execution.custom_json_object::jsonb->'statistics', '{}'::jsonb) AS statistics
        FROM latest_executions latest
        JOIN perch.instrument_execution job_execution ON job_execution.id = latest.execution_id
        LEFT JOIN perch.instrument_unit task_unit ON task_unit.parent_id = latest.job_id
        LEFT JOIN perch.instrument_execution task_execution
          ON task_execution.instrument_unit_id = task_unit.id
         AND (v_project_id IS NULL OR task_execution.project_id = v_project_id)
        GROUP BY latest.name, latest.application_name, latest.system_name,
                 job_execution.id, job_execution.exception, job_execution.start_time,
                 job_execution.custom_json_object, latest.row_num
    ), aggregated_statistics AS (
        SELECT json_build_object(
            'job', statistics.name,
            'application', statistics.application_name,
            'system', statistics.system_name,
            'workload_category', NULLIF(lower(trim(v_workload_category)), ''),
            'executions', json_agg(json_build_object(
                'execution_number', statistics.row_num,
                'successful', statistics.exception IS NULL,
                'exception', statistics.exception,
                'start_at', statistics.start_at,
                'statistics', statistics.statistics
            ) ORDER BY statistics.row_num)
        ) AS aggregated_statistics
        FROM execution_statistics statistics
        GROUP BY statistics.name, statistics.application_name, statistics.system_name
    )
    SELECT json_agg(aggregated.aggregated_statistics)
    INTO v_data
    FROM aggregated_statistics aggregated;

    RETURN COALESCE(v_data, '[]'::json);
END;
$function$;

ALTER FUNCTION perch.matches_operations_workload(character, character varying, character varying)
    OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_job_executions_count(json)
    OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_jobs_success_rate(json)
    OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_latest_job_executions(json)
    OWNER TO ea_database_owner;

ALTER FUNCTION perch.matches_operations_workload(character, character varying, character varying)
    SECURITY DEFINER SET search_path TO perch, public;
ALTER FUNCTION perch.get_job_executions_count(json)
    SECURITY DEFINER SET search_path TO perch, public;
ALTER FUNCTION perch.get_jobs_success_rate(json)
    SECURITY DEFINER SET search_path TO perch, public;
ALTER FUNCTION perch.get_latest_job_executions(json)
    SECURITY DEFINER SET search_path TO perch, public;

GRANT EXECUTE ON FUNCTION perch.matches_operations_workload(character, character varying, character varying) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_job_executions_count(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_jobs_success_rate(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_latest_job_executions(json) TO ea_runtime;
