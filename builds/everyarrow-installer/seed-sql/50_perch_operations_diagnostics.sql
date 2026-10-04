-- Exact-run diagnostics and coherent Operations aggregates (ea-internals #74).
--
-- This file is both a fresh-install seed and an ordered upgrade. Keep the
-- Operations dashboard functions on one predicate set so a failure shown in
-- the ranking necessarily contributes to the displayed success rate.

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
    IF v_category IS NULL OR v_category = 'web_service' THEN
        RETURN lower(unit_type) = 'j';
    END IF;

    IF v_category = 'data_pipeline' THEN
        RETURN lower(unit_type) = 't'
           AND v_application IN ('dittoe', 'dittoe runner', 'tap', 'tap runner');
    END IF;

    RAISE EXCEPTION 'Unsupported Perch workload_category: %', workload_category;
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
    v_failure_count integer;
    v_execution_count integer;
BEGIN
    SELECT count(execution.id) FILTER (WHERE execution.exception IS NOT NULL),
           count(execution.id)
    INTO v_failure_count, v_execution_count
    FROM perch.instrument_unit unit_row
    JOIN perch.instrument_execution execution
      ON execution.instrument_unit_id = unit_row.id
    JOIN perch.environment environment_row
      ON environment_row.id = unit_row.environment_id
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

    RETURN round(
        (1.0 - (v_failure_count::decimal / v_execution_count::decimal)) * 100,
        2
    )::text::json;
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_jobs_with_most_errors(params json)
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
    v_limit integer := COALESCE(NULLIF(params->>'limit', '')::integer, 10);
    v_data json;
BEGIN
    SELECT json_agg(ranked_job ORDER BY failure_count DESC, name)
    INTO v_data
    FROM (
        SELECT json_build_object(
                   'id', unit_row.id,
                   'name', unit_row.name,
                   'application_name', unit_row.application_name,
                   'system_name', unit_row.system_name,
                   'count', count(execution.id)
               ) AS ranked_job,
               unit_row.name,
               count(execution.id) AS failure_count
        FROM perch.instrument_unit unit_row
        JOIN perch.instrument_execution execution
          ON execution.instrument_unit_id = unit_row.id
        JOIN perch.environment environment_row
          ON environment_row.id = unit_row.environment_id
        WHERE perch.matches_operations_workload(
                  unit_row.type,
                  unit_row.application_name,
                  v_workload_category
              )
          AND unit_row.customer_id = (params->>'customer_id')::uuid
          AND execution.exception IS NOT NULL
          AND (v_project_id IS NULL OR execution.project_id = v_project_id)
          AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
          AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
          AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.end_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
        GROUP BY unit_row.id, unit_row.name, unit_row.application_name, unit_row.system_name
        ORDER BY failure_count DESC, unit_row.name
        LIMIT v_limit
    ) failures;

    RETURN COALESCE(v_data, '[]'::json);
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
    WITH ranked_executions AS (
        SELECT unit_row.name,
               unit_row.application_name,
               unit_row.system_name,
               execution.id AS execution_id,
               execution.start_time,
               execution.end_time,
               execution.runtime_env,
               execution.exception,
               execution.custom_json_object,
               row_number() OVER (
                   PARTITION BY unit_row.name, unit_row.application_name, unit_row.system_name
                   ORDER BY execution.start_time DESC, execution.id
               ) AS execution_number
        FROM perch.instrument_unit unit_row
        JOIN perch.instrument_execution execution
          ON execution.instrument_unit_id = unit_row.id
        JOIN perch.environment environment_row
          ON environment_row.id = unit_row.environment_id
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
        SELECT *
        FROM ranked_executions
        WHERE execution_number <= v_latest_executions_limit
    ), grouped_jobs AS (
        SELECT json_build_object(
                   'job', latest.name,
                   'application', latest.application_name,
                   'system', latest.system_name,
                   'workload_category', NULLIF(lower(trim(v_workload_category)), ''),
                   'executions', json_agg(
                       json_build_object(
                           'execution_number', latest.execution_number,
                           'execution_id', latest.execution_id,
                           'successful', latest.exception IS NULL,
                           'exception', latest.exception,
                           'start_at', latest.start_time,
                           'end_at', latest.end_time,
                           'runtime_environment', latest.runtime_env,
                           'statistics', NULLIF(latest.custom_json_object::jsonb->'statistics', '{}'::jsonb),
                           'details', NULLIF(
                               latest.custom_json_object::jsonb
                                   - ARRAY['statistics', 'payload', 'actor'],
                               '{}'::jsonb
                           )
                       ) ORDER BY latest.execution_number
                   )
               ) AS grouped_job
        FROM latest_executions latest
        GROUP BY latest.name, latest.application_name, latest.system_name
    )
    SELECT json_agg(grouped.grouped_job)
    INTO v_data
    FROM grouped_jobs grouped;

    RETURN COALESCE(v_data, '[]'::json);
END;
$function$;

ALTER FUNCTION perch.matches_operations_workload(character, character varying, character varying)
    OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_jobs_success_rate(json)
    OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_jobs_with_most_errors(json)
    OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_latest_job_executions(json)
    OWNER TO ea_database_owner;

ALTER FUNCTION perch.matches_operations_workload(character, character varying, character varying)
    SECURITY DEFINER SET search_path TO perch, public;
ALTER FUNCTION perch.get_jobs_success_rate(json)
    SECURITY DEFINER SET search_path TO perch, public;
ALTER FUNCTION perch.get_jobs_with_most_errors(json)
    SECURITY DEFINER SET search_path TO perch, public;
ALTER FUNCTION perch.get_latest_job_executions(json)
    SECURITY DEFINER SET search_path TO perch, public;

GRANT EXECUTE ON FUNCTION perch.matches_operations_workload(character, character varying, character varying) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_jobs_success_rate(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_jobs_with_most_errors(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_latest_job_executions(json) TO ea_runtime;
