CREATE OR REPLACE FUNCTION perch.enforce_instrument_execution_project_scope()
RETURNS trigger
LANGUAGE plpgsql
AS $function$
DECLARE
    v_parent_customer_id uuid;
    v_parent_project_id uuid;
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.project_id IS DISTINCT FROM OLD.project_id THEN
        RAISE EXCEPTION 'Perch execution project correlation is immutable';
    END IF;

    IF NEW.parent_id IS NOT NULL THEN
        SELECT parent.customer_id, parent.project_id
        INTO v_parent_customer_id, v_parent_project_id
        FROM perch.instrument_execution parent
        WHERE parent.id = NEW.parent_id;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Perch parent execution not found: %', NEW.parent_id;
        END IF;

        NEW.customer_id := COALESCE(NEW.customer_id, v_parent_customer_id);
        IF NEW.customer_id IS DISTINCT FROM v_parent_customer_id THEN
            RAISE EXCEPTION 'Perch child execution customer must match its parent';
        END IF;
        IF NEW.project_id IS NULL THEN
            NEW.project_id := v_parent_project_id;
        ELSIF NEW.project_id IS DISTINCT FROM v_parent_project_id THEN
            RAISE EXCEPTION 'Perch child execution project must match its parent';
        END IF;
    END IF;

    IF NEW.project_id IS NOT NULL THEN
        IF NEW.customer_id IS NULL THEN
            RAISE EXCEPTION 'customer_id is required for a project-owned Perch execution';
        END IF;
        IF NOT EXISTS (
            SELECT 1
            FROM event_manager.project project_row
            WHERE project_row.id = NEW.project_id
              AND project_row.customer_id = NEW.customer_id
        ) THEN
            RAISE EXCEPTION 'Perch project is not owned by execution customer';
        END IF;
    END IF;
    RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS instrument_execution_project_scope_trigger
    ON perch.instrument_execution;
CREATE TRIGGER instrument_execution_project_scope_trigger
BEFORE INSERT OR UPDATE OF project_id, customer_id, parent_id
ON perch.instrument_execution
FOR EACH ROW
EXECUTE FUNCTION perch.enforce_instrument_execution_project_scope();

CREATE OR REPLACE FUNCTION perch.start_instrument_execution(
    params json,
    p_unit_type text,
    p_unit_id_key text)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_unit_id uuid := NULLIF(NULLIF(trim(params->>p_unit_id_key), ''), 'null')::uuid;
    v_parent_id uuid := NULLIF(NULLIF(trim(params->>'parent_id'), ''), 'null')::uuid;
    v_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    v_project_id uuid := NULLIF(NULLIF(trim(params->>'project_id'), ''), 'null')::uuid;
    v_user_id uuid := NULLIF(NULLIF(trim(COALESCE(
        params->>'principal_id',
        params->>'user_id',
        params->'custom_json_object'->'actor'->>'principal_id',
        params->'custom_json_object'->'actor'->>'user_id'
    )), ''), 'null')::uuid;
    v_runtime_env varchar := trim(params->>'runtime_env');
    v_traffic_classification varchar := lower(COALESCE(
        NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    v_custom_json_object jsonb;
    v_unit_customer_id uuid;
    v_enabled boolean;
    v_execution_id uuid;
    v_start_time timestamp without time zone := localtimestamp;
BEGIN
    IF v_unit_id IS NULL THEN
        RAISE EXCEPTION '% is required', p_unit_id_key;
    END IF;
    IF v_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification';
    END IF;

    v_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object'
            THEN (params->'custom_json_object')::jsonb
        WHEN NULLIF(params->>'custom_json_object', '') IS NOT NULL
            THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT unit_row.customer_id, unit_row.enabled
    INTO v_unit_customer_id, v_enabled
    FROM perch.instrument_unit unit_row
    WHERE unit_row.id = v_unit_id
      AND lower(unit_row.type) = lower(p_unit_type);
    IF NOT FOUND THEN
        RAISE EXCEPTION 'No % instrument unit found with specified id', p_unit_type;
    END IF;
    IF v_enabled IS DISTINCT FROM true THEN
        RAISE EXCEPTION 'Perch instrument unit is not enabled';
    END IF;

    v_customer_id := COALESCE(v_customer_id, v_unit_customer_id);
    IF v_customer_id IS DISTINCT FROM v_unit_customer_id THEN
        RAISE EXCEPTION 'Perch execution customer must match its instrument unit';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object,
        parent_id, customer_id, project_id, user_id, traffic_classification
    ) VALUES (
        v_unit_id, v_start_time, v_runtime_env, v_custom_json_object,
        v_parent_id, v_customer_id, v_project_id, v_user_id, v_traffic_classification
    )
    RETURNING id INTO v_execution_id;

    RETURN jsonb_build_object('execution_id', v_execution_id, 'start_time', v_start_time);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.start_group(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_execution jsonb;
BEGIN
    v_execution := perch.start_instrument_execution(params, 'g', 'group_id');
    RETURN json_build_object('group_execution_id', v_execution->>'execution_id');
END;
$function$;

CREATE OR REPLACE FUNCTION perch.start_job(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_execution jsonb;
BEGIN
    v_execution := perch.start_instrument_execution(params, 'j', 'job_id');
    RETURN json_build_object(
        'job_execution_id', v_execution->>'execution_id',
        'start_time', v_execution->>'start_time');
END;
$function$;

CREATE OR REPLACE FUNCTION perch.start_task(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_execution jsonb;
BEGIN
    v_execution := perch.start_instrument_execution(params, 't', 'task_id');
    RETURN json_build_object('task_execution_id', v_execution->>'execution_id');
END;
$function$;

CREATE OR REPLACE FUNCTION perch.instrument_execution_insert(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = perch, public
AS $function$
DECLARE
    v_rows json;
    v_count integer;
BEGIN
    v_rows := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
    SELECT json_array_length(v_rows) INTO v_count;
    IF v_count > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;

    INSERT INTO perch.instrument_execution (
        id, instrument_unit_id, start_time, end_time, exception, runtime_env,
        custom_json_object, parent_id, user_id, customer_id, project_id,
        traffic_classification
    )
    SELECT rows.id, rows.instrument_unit_id, rows.start_time, rows.end_time,
           rows.exception, rows.runtime_env, rows.custom_json_object, rows.parent_id,
           rows.user_id, COALESCE(rows.customer_id, unit_row.customer_id), rows.project_id,
           COALESCE(rows.traffic_classification, 'unclassified')
    FROM json_to_recordset(v_rows) AS rows(
        id uuid, instrument_unit_id uuid, start_time timestamp, end_time timestamp,
        exception text, runtime_env varchar, custom_json_object jsonb, parent_id uuid,
        user_id uuid, customer_id uuid, project_id uuid, traffic_classification varchar)
    LEFT JOIN perch.instrument_unit unit_row ON unit_row.id = rows.instrument_unit_id;

    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.delete_instrument_execution_insert(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = perch, public
AS $function$
DECLARE
    v_rows json;
    v_count integer;
BEGIN
    v_rows := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
    SELECT json_array_length(v_rows) INTO v_count;
    IF v_count > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;

    INSERT INTO perch.delete_instrument_execution (
        id, instrument_unit_id, start_time, end_time, exception, runtime_env,
        custom_json_object, customer_id, project_id, parent_id, traffic_classification
    )
    SELECT rows.id, rows.instrument_unit_id, rows.start_time, rows.end_time,
           rows.exception, rows.runtime_env, rows.custom_json_object,
           COALESCE(rows.customer_id, active.customer_id),
           COALESCE(rows.project_id, active.project_id), rows.parent_id,
           COALESCE(rows.traffic_classification, 'unclassified')
    FROM json_to_recordset(v_rows) AS rows(
        id uuid, instrument_unit_id uuid, start_time timestamp, end_time timestamp,
        exception text, runtime_env varchar, custom_json_object jsonb, customer_id uuid,
        project_id uuid, parent_id uuid, traffic_classification varchar)
    LEFT JOIN perch.instrument_execution active ON active.id = rows.id;

    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_project_runs(params json)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_limit integer := LEAST(GREATEST(COALESCE(NULLIF(params->>'limit', '')::integer, 50), 1), 200);
    v_offset integer := GREATEST(COALESCE(NULLIF(params->>'offset', '')::integer, 0), 0);
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'customer_id and project_id are required';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id
    ) THEN
        RAISE EXCEPTION 'Project not found for customer';
    END IF;

    WITH execution_history AS (
        SELECT execution.id, execution.instrument_unit_id, execution.start_time,
               execution.end_time, execution.exception, execution.runtime_env,
               execution.custom_json_object, execution.parent_id,
               execution.customer_id, execution.project_id,
               execution.traffic_classification, false AS retained
        FROM perch.instrument_execution execution
        UNION ALL
        SELECT retained.id, retained.instrument_unit_id, retained.start_time,
               retained.end_time, retained.exception, retained.runtime_env,
               retained.custom_json_object, retained.parent_id,
               retained.customer_id, retained.project_id,
               retained.traffic_classification, true AS retained
        FROM perch.delete_instrument_execution retained
        WHERE NOT EXISTS (
            SELECT 1 FROM perch.instrument_execution active WHERE active.id = retained.id
        )
    ), bounded_runs AS (
        SELECT jsonb_build_object(
            'execution_id', execution.id,
            'project_id', execution.project_id,
            'job_id', unit_row.id,
            'parent_execution_id', execution.parent_id,
            'job_name', unit_row.name,
            'application_name', unit_row.application_name,
            'system_name', unit_row.system_name,
            'start_time', execution.start_time,
            'end_time', execution.end_time,
            'duration_ms', CASE WHEN execution.start_time IS NULL THEN NULL ELSE
                round(extract(epoch FROM (COALESCE(execution.end_time, localtimestamp) - execution.start_time)) * 1000) END,
            'status', CASE
                WHEN execution.end_time IS NULL THEN 'RUNNING'
                WHEN execution.exception IS NOT NULL THEN 'FAILED'
                ELSE 'SUCCEEDED' END,
            'exception', execution.exception,
            'runtime_env', execution.runtime_env,
            'traffic_classification', execution.traffic_classification,
            'statistics', execution.custom_json_object->'statistics',
            'retained_history', execution.retained
        ) AS run, execution.start_time
        FROM execution_history execution
        JOIN perch.instrument_unit unit_row ON unit_row.id = execution.instrument_unit_id
        WHERE execution.customer_id = v_customer_id
          AND execution.project_id = v_project_id
          AND lower(unit_row.type) = 'j'
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
        ORDER BY execution.start_time DESC, execution.id
        LIMIT v_limit OFFSET v_offset
    )
    SELECT COALESCE(jsonb_agg(run ORDER BY start_time DESC), '[]'::jsonb)
    INTO v_result
    FROM bounded_runs;
    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_project_logs(params json)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_execution_id uuid := NULLIF(params->>'execution_id', '')::uuid;
    v_message_limit integer := LEAST(GREATEST(COALESCE(NULLIF(params->>'limit', '')::integer, 200), 1), 1000);
    v_execution jsonb;
    v_messages jsonb;
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL OR v_project_id IS NULL OR v_execution_id IS NULL THEN
        RAISE EXCEPTION 'customer_id, project_id, and execution_id are required';
    END IF;

    WITH execution_history AS (
        SELECT execution.id, execution.instrument_unit_id, execution.start_time,
               execution.end_time, execution.exception, execution.runtime_env,
               execution.custom_json_object, execution.customer_id,
               execution.project_id, execution.traffic_classification, false AS retained
        FROM perch.instrument_execution execution
        WHERE execution.id = v_execution_id
        UNION ALL
        SELECT retained.id, retained.instrument_unit_id, retained.start_time,
               retained.end_time, retained.exception, retained.runtime_env,
               retained.custom_json_object, retained.customer_id,
               retained.project_id, retained.traffic_classification, true AS retained
        FROM perch.delete_instrument_execution retained
        WHERE retained.id = v_execution_id
          AND NOT EXISTS (
              SELECT 1 FROM perch.instrument_execution active WHERE active.id = retained.id
          )
    )
    SELECT jsonb_build_object(
        'execution_id', execution.id,
        'project_id', execution.project_id,
        'job_id', unit_row.id,
        'job_name', unit_row.name,
        'application_name', unit_row.application_name,
        'system_name', unit_row.system_name,
        'start_time', execution.start_time,
        'end_time', execution.end_time,
        'exception', execution.exception,
        'runtime_env', execution.runtime_env,
        'traffic_classification', execution.traffic_classification,
        'statistics', execution.custom_json_object->'statistics',
        'retained_history', execution.retained
    ), CASE
        WHEN jsonb_typeof(execution.custom_json_object->'messages') = 'array'
            THEN execution.custom_json_object->'messages'
        ELSE '[]'::jsonb
    END
    INTO v_execution, v_messages
    FROM execution_history execution
    JOIN perch.instrument_unit unit_row ON unit_row.id = execution.instrument_unit_id
    WHERE execution.customer_id = v_customer_id
      AND execution.project_id = v_project_id
    LIMIT 1;

    IF v_execution IS NULL THEN
        RAISE EXCEPTION 'Project execution not found for customer';
    END IF;

    SELECT COALESCE(jsonb_agg(message ORDER BY ordinal), '[]'::jsonb)
    INTO v_result
    FROM jsonb_array_elements(v_messages) WITH ORDINALITY AS messages(message, ordinal)
    WHERE ordinal > GREATEST(jsonb_array_length(v_messages) - v_message_limit, 0);

    RETURN v_execution || jsonb_build_object('messages', v_result);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_project_metrics(params json)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'customer_id and project_id are required';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id
    ) THEN
        RAISE EXCEPTION 'Project not found for customer';
    END IF;

    WITH execution_history AS (
        SELECT execution.id, execution.instrument_unit_id, execution.start_time,
               execution.end_time, execution.exception, execution.custom_json_object,
               execution.customer_id, execution.project_id,
               execution.traffic_classification
        FROM perch.instrument_execution execution
        UNION ALL
        SELECT retained.id, retained.instrument_unit_id, retained.start_time,
               retained.end_time, retained.exception, retained.custom_json_object,
               retained.customer_id, retained.project_id,
               retained.traffic_classification
        FROM perch.delete_instrument_execution retained
        WHERE NOT EXISTS (
            SELECT 1 FROM perch.instrument_execution active WHERE active.id = retained.id
        )
    ), scoped AS (
        SELECT execution.*
        FROM execution_history execution
        JOIN perch.instrument_unit unit_row ON unit_row.id = execution.instrument_unit_id
        WHERE execution.customer_id = v_customer_id
          AND execution.project_id = v_project_id
          AND lower(unit_row.type) = 'j'
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
    ), aggregate AS (
        SELECT count(*) AS total_runs,
               count(*) FILTER (WHERE end_time IS NULL) AS running_runs,
               count(*) FILTER (WHERE end_time IS NOT NULL AND exception IS NOT NULL) AS failed_runs,
               count(*) FILTER (WHERE end_time IS NOT NULL AND exception IS NULL) AS successful_runs,
               count(*) FILTER (WHERE end_time IS NOT NULL) AS completed_runs,
               COALESCE(sum(CASE
                   WHEN custom_json_object->'statistics'->>'rows' ~ '^-?[0-9]+$'
                       THEN (custom_json_object->'statistics'->>'rows')::bigint ELSE 0 END), 0) AS rows,
               COALESCE(sum(CASE
                   WHEN custom_json_object->'statistics'->>'bytes' ~ '^-?[0-9]+$'
                       THEN (custom_json_object->'statistics'->>'bytes')::bigint ELSE 0 END), 0) AS bytes,
               avg(extract(epoch FROM (end_time - start_time)) * 1000)
                   FILTER (WHERE end_time IS NOT NULL AND start_time IS NOT NULL) AS average_duration_ms,
               max(start_time) AS latest_start_time
        FROM scoped
    )
    SELECT jsonb_build_object(
        'project_id', v_project_id,
        'total_runs', total_runs,
        'running_runs', running_runs,
        'failed_runs', failed_runs,
        'successful_runs', successful_runs,
        'success_rate', CASE WHEN completed_runs = 0 THEN 0
            ELSE round(successful_runs::numeric * 100 / completed_runs, 2) END,
        'rows', rows,
        'bytes', bytes,
        'average_duration_ms', round(average_duration_ms),
        'latest_start_time', latest_start_time
    )
    INTO v_result
    FROM aggregate;
    RETURN v_result;
END;
$function$;
