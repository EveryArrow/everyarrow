-- Canonical Perch Operations hierarchy (ea-internals #76).
--
-- Unit identity is scoped to its declared parent. The Operations read model
-- then projects that stable definition hierarchy as bounded nested JSON while
-- retaining the exact execution identifiers required for diagnostics.

DROP INDEX IF EXISTS perch.instrument_unit_customer_name_application_type_unique;

CREATE UNIQUE INDEX IF NOT EXISTS instrument_unit_customer_parent_name_application_type_unique
    ON perch.instrument_unit (
        customer_id,
        parent_id,
        lower(trim(name)),
        lower(trim(application_name)),
        lower(trim(type))
    ) NULLS NOT DISTINCT;

CREATE OR REPLACE FUNCTION perch.create_job(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO perch, public
AS $function$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_name varchar := NULLIF(trim(params->>'name'), '');
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_description varchar := NULLIF(trim(params->>'description'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    var_enabled boolean := coalesce(NULLIF(params->>'enabled', '')::boolean, false);
    var_group_id uuid := NULLIF(NULLIF(trim(params->>'group_id'), ''), 'null')::uuid;
    var_environment_id integer;
    var_job_id uuid;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to create a Perch job.';
    END IF;
    IF var_name IS NULL THEN
        RAISE EXCEPTION 'name is required to create a Perch job.';
    END IF;
    IF var_application_name IS NULL THEN
        RAISE EXCEPTION 'application_name is required to create a Perch job.';
    END IF;
    IF var_group_id IS NOT NULL AND NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit
        WHERE id = var_group_id
          AND customer_id = var_customer_id
          AND lower(trim(type)) = 'g'
    ) THEN
        RAISE EXCEPTION 'Group does not exist for this customer.';
    END IF;

    SELECT id INTO var_environment_id
    FROM perch.environment
    WHERE var_environment IS NOT NULL
      AND lower(name) = lower(var_environment)
    LIMIT 1;

    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, updated_at, type, parent_id, environment_id
    ) VALUES (
        var_customer_id, var_name, var_application_name, var_system_name, var_description,
        var_enabled, localtimestamp, localtimestamp, 'j', var_group_id, var_environment_id
    )
    ON CONFLICT DO NOTHING
    RETURNING id INTO var_job_id;

    IF var_job_id IS NULL THEN
        SELECT id INTO var_job_id
        FROM perch.instrument_unit
        WHERE customer_id = var_customer_id
          AND parent_id IS NOT DISTINCT FROM var_group_id
          AND lower(trim(name)) = lower(var_name)
          AND lower(trim(application_name)) = lower(var_application_name)
          AND lower(trim(type)) = 'j'
        ORDER BY created_at ASC NULLS LAST, id ASC
        LIMIT 1;
    END IF;

    IF var_job_id IS NULL THEN
        RAISE EXCEPTION 'Perch job could not be created or resolved.';
    END IF;

    RETURN json_build_object('job_id', var_job_id);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.create_task(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO perch, public
AS $function$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_name varchar := NULLIF(trim(params->>'name'), '');
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_description varchar := NULLIF(trim(params->>'description'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    var_enabled boolean := coalesce(NULLIF(params->>'enabled', '')::boolean, false);
    var_job_id uuid := NULLIF(NULLIF(trim(params->>'job_id'), ''), 'null')::uuid;
    var_environment_id integer;
    var_task_id uuid;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to create a Perch task.';
    END IF;
    IF var_name IS NULL THEN
        RAISE EXCEPTION 'name is required to create a Perch task.';
    END IF;
    IF var_application_name IS NULL THEN
        RAISE EXCEPTION 'application_name is required to create a Perch task.';
    END IF;
    IF var_job_id IS NOT NULL AND NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit
        WHERE id = var_job_id
          AND customer_id = var_customer_id
          AND lower(trim(type)) = 'j'
    ) THEN
        RAISE EXCEPTION 'Job does not exist for this customer.';
    END IF;

    SELECT id INTO var_environment_id
    FROM perch.environment
    WHERE var_environment IS NOT NULL
      AND lower(name) = lower(var_environment)
    LIMIT 1;

    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, updated_at, type, parent_id, environment_id
    ) VALUES (
        var_customer_id, var_name, var_application_name, var_system_name, var_description,
        var_enabled, localtimestamp, localtimestamp, 't', var_job_id, var_environment_id
    )
    ON CONFLICT DO NOTHING
    RETURNING id INTO var_task_id;

    IF var_task_id IS NULL THEN
        SELECT id INTO var_task_id
        FROM perch.instrument_unit
        WHERE customer_id = var_customer_id
          AND parent_id IS NOT DISTINCT FROM var_job_id
          AND lower(trim(name)) = lower(var_name)
          AND lower(trim(application_name)) = lower(var_application_name)
          AND lower(trim(type)) = 't'
        ORDER BY created_at ASC NULLS LAST, id ASC
        LIMIT 1;
    END IF;

    IF var_task_id IS NULL THEN
        RAISE EXCEPTION 'Perch task could not be created or resolved.';
    END IF;

    RETURN json_build_object('task_id', var_task_id);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_job_by_name(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO perch, public
AS $function$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_job_name varchar := NULLIF(trim(params->>'job_name'), '');
    var_group_id uuid := NULLIF(NULLIF(trim(params->>'group_id'), ''), 'null')::uuid;
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    result_json json;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to resolve a Perch job.';
    END IF;
    IF var_job_name IS NULL THEN
        RAISE EXCEPTION 'job_name is required to resolve a Perch job.';
    END IF;

    SELECT json_build_object(
        'job_id', unit_row.id,
        'name', unit_row.name,
        'application_name', unit_row.application_name,
        'system_name', unit_row.system_name,
        'description', unit_row.description,
        'environment', environment_row.name,
        'enabled', unit_row.enabled,
        'created_at', unit_row.created_at,
        'updated_at', unit_row.updated_at,
        'customer_id', unit_row.customer_id,
        'group_id', unit_row.parent_id
    )
    INTO result_json
    FROM perch.instrument_unit unit_row
    LEFT JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
    WHERE unit_row.customer_id = var_customer_id
      AND unit_row.parent_id IS NOT DISTINCT FROM var_group_id
      AND lower(trim(unit_row.name)) = lower(var_job_name)
      AND lower(trim(unit_row.type)) = 'j'
      AND (var_application_name IS NULL
           OR lower(trim(unit_row.application_name)) = lower(var_application_name))
      AND (var_system_name IS NULL
           OR lower(coalesce(trim(unit_row.system_name), '')) = lower(var_system_name))
      AND (var_environment IS NULL
           OR lower(coalesce(environment_row.name, '')) = lower(var_environment))
    ORDER BY unit_row.created_at ASC NULLS LAST, unit_row.id ASC
    LIMIT 1;

    RETURN COALESCE(result_json, '{}'::json);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_task_by_name(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO perch, public
AS $function$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_task_name varchar := NULLIF(trim(params->>'task_name'), '');
    var_job_id uuid := NULLIF(NULLIF(trim(params->>'job_id'), ''), 'null')::uuid;
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    result_json json;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to resolve a Perch task.';
    END IF;
    IF var_task_name IS NULL THEN
        RAISE EXCEPTION 'task_name is required to resolve a Perch task.';
    END IF;

    SELECT json_build_object(
        'task_id', unit_row.id,
        'name', unit_row.name,
        'application_name', unit_row.application_name,
        'system_name', unit_row.system_name,
        'description', unit_row.description,
        'environment', environment_row.name,
        'enabled', unit_row.enabled,
        'created_at', unit_row.created_at,
        'updated_at', unit_row.updated_at,
        'customer_id', unit_row.customer_id,
        'job_id', unit_row.parent_id
    )
    INTO result_json
    FROM perch.instrument_unit unit_row
    LEFT JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
    WHERE unit_row.customer_id = var_customer_id
      AND unit_row.parent_id IS NOT DISTINCT FROM var_job_id
      AND lower(trim(unit_row.name)) = lower(var_task_name)
      AND lower(trim(unit_row.type)) = 't'
      AND (var_application_name IS NULL
           OR lower(trim(unit_row.application_name)) = lower(var_application_name))
      AND (var_system_name IS NULL
           OR lower(coalesce(trim(unit_row.system_name), '')) = lower(var_system_name))
      AND (var_environment IS NULL
           OR lower(coalesce(environment_row.name, '')) = lower(var_environment))
    ORDER BY unit_row.created_at ASC NULLS LAST, unit_row.id ASC
    LIMIT 1;

    RETURN COALESCE(result_json, '{}'::json);
END;
$function$;

-- Repair only the demonstrated DITTOE defect. Execution ancestry identifies
-- the Job under which each historical Task actually ran; no generic producer
-- hierarchy is inferred or rewritten.
INSERT INTO perch.instrument_unit (
    customer_id, name, application_name, system_name, description, type,
    parent_id, enabled, created_at, updated_at, environment_id, is_system
)
SELECT DISTINCT
    task.customer_id,
    task.name,
    task.application_name,
    task.system_name,
    task.description,
    task.type,
    parent_execution.instrument_unit_id,
    task.enabled,
    task.created_at,
    localtimestamp,
    task.environment_id,
    task.is_system
FROM perch.instrument_execution task_execution
JOIN perch.instrument_unit task
  ON task.id = task_execution.instrument_unit_id
 AND lower(trim(task.type)) = 't'
 AND lower(trim(task.application_name)) = 'dittoe'
 AND lower(coalesce(trim(task.system_name), '')) = 'everyarrow'
JOIN perch.instrument_execution parent_execution
  ON parent_execution.id = task_execution.parent_id
JOIN perch.instrument_unit parent_job
  ON parent_job.id = parent_execution.instrument_unit_id
 AND parent_job.customer_id = task.customer_id
 AND lower(trim(parent_job.type)) = 'j'
WHERE task.parent_id IS DISTINCT FROM parent_job.id
ON CONFLICT DO NOTHING;

UPDATE perch.instrument_execution task_execution
SET instrument_unit_id = corrected_task.id
FROM perch.instrument_unit original_task,
     perch.instrument_execution parent_execution,
     perch.instrument_unit parent_job,
     perch.instrument_unit corrected_task
WHERE original_task.id = task_execution.instrument_unit_id
  AND lower(trim(original_task.type)) = 't'
  AND lower(trim(original_task.application_name)) = 'dittoe'
  AND lower(coalesce(trim(original_task.system_name), '')) = 'everyarrow'
  AND parent_execution.id = task_execution.parent_id
  AND parent_job.id = parent_execution.instrument_unit_id
  AND parent_job.customer_id = original_task.customer_id
  AND lower(trim(parent_job.type)) = 'j'
  AND original_task.parent_id IS DISTINCT FROM parent_job.id
  AND corrected_task.customer_id = original_task.customer_id
  AND corrected_task.parent_id = parent_job.id
  AND lower(trim(corrected_task.name)) = lower(trim(original_task.name))
  AND lower(trim(corrected_task.application_name)) = lower(trim(original_task.application_name))
  AND lower(trim(corrected_task.type)) = 't';

DROP FUNCTION IF EXISTS perch.build_operations_unit_node(uuid, jsonb, uuid[], uuid[], integer);

CREATE OR REPLACE FUNCTION perch.get_latest_job_executions(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO perch, public
SET work_mem TO '64MB'
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_application_name varchar := NULLIF(params->>'application_name', '');
    v_system_name varchar := NULLIF(params->>'system_name', '');
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_hide_internal boolean := COALESCE(
        NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_workload_category varchar := NULLIF(lower(trim(params->>'workload_category')), '');
    v_max_nodes integer := LEAST(2000, GREATEST(1,
        COALESCE(NULLIF(params->>'max_nodes', '')::integer, 1000)));
    v_execution_limit integer := LEAST(25, GREATEST(1,
        COALESCE(NULLIF(params->>'latest_executions_limit', '')::integer, 10)));
    v_max_depth integer := LEAST(32, GREATEST(1,
        COALESCE(NULLIF(params->>'max_depth', '')::integer, 10)));
    v_node_count integer;
    v_depth integer;
    v_data jsonb;
BEGIN
    IF v_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required for Perch Operations.';
    END IF;
    IF v_workload_category IS NOT NULL
       AND v_workload_category NOT IN ('data_pipeline', 'web_service') THEN
        RAISE EXCEPTION 'Unsupported Perch workload_category: %', v_workload_category;
    END IF;

    DROP TABLE IF EXISTS pg_temp.perch_operations_nodes;
    CREATE TEMP TABLE pg_temp.perch_operations_nodes (
        id uuid PRIMARY KEY,
        parent_id uuid,
        depth integer NOT NULL,
        sort_name varchar NOT NULL,
        sort_type character(1) NOT NULL,
        node jsonb NOT NULL
    ) ON COMMIT DROP;
    TRUNCATE pg_temp.perch_operations_nodes;

    WITH RECURSIVE eligible AS (
        SELECT unit_row.id
        FROM perch.instrument_unit unit_row
        LEFT JOIN perch.environment environment_row
          ON environment_row.id = unit_row.environment_id
        WHERE unit_row.customer_id = v_customer_id
          AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
          AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
          AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
          AND (
              v_workload_category IS NULL
              OR (v_workload_category = 'data_pipeline'
                  AND lower(trim(unit_row.application_name)) IN
                      ('dittoe', 'dittoe runner', 'tap', 'tap runner'))
              OR (v_workload_category = 'web_service' AND lower(trim(unit_row.type)) = 'j')
          )
          AND (
              v_project_id IS NULL
              OR EXISTS (
                  SELECT 1
                  FROM perch.instrument_execution execution
                  WHERE execution.instrument_unit_id = unit_row.id
                    AND execution.customer_id = v_customer_id
                    AND execution.project_id = v_project_id
                    AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
                    AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
                    AND (NOT v_hide_internal
                         OR execution.traffic_classification <> 'platform_internal')
              )
          )
    ), ancestors(id, path, depth) AS (
        SELECT eligible.id, ARRAY[eligible.id], 0
        FROM eligible
        UNION ALL
        SELECT parent.id, ancestors.path || parent.id, ancestors.depth + 1
        FROM ancestors
        JOIN perch.instrument_unit child ON child.id = ancestors.id
        JOIN perch.instrument_unit parent ON parent.id = child.parent_id
        WHERE parent.customer_id = v_customer_id
          AND ancestors.depth < 32
          AND NOT parent.id = ANY(ancestors.path)
    ), descendants(id, path, depth) AS (
        SELECT eligible.id, ARRAY[eligible.id], 0
        FROM eligible
        UNION ALL
        SELECT child.id, descendants.path || child.id, descendants.depth + 1
        FROM descendants
        JOIN perch.instrument_unit child ON child.parent_id = descendants.id
        WHERE child.customer_id = v_customer_id
          AND v_project_id IS NULL
          AND descendants.depth < 32
          AND NOT child.id = ANY(descendants.path)
    ), allowed AS (
        SELECT id FROM ancestors
        UNION
        SELECT id FROM descendants
    ), roots AS (
        SELECT unit_row.id
        FROM perch.instrument_unit unit_row
        JOIN allowed ON allowed.id = unit_row.id
        WHERE unit_row.parent_id IS NULL
           OR NOT EXISTS (SELECT 1 FROM allowed parent WHERE parent.id = unit_row.parent_id)
    ), hierarchy(id, parent_id, depth, path) AS (
        SELECT unit_row.id, unit_row.parent_id, 0, ARRAY[unit_row.id]
        FROM roots
        JOIN perch.instrument_unit unit_row ON unit_row.id = roots.id
        UNION ALL
        SELECT child.id, child.parent_id, hierarchy.depth + 1, hierarchy.path || child.id
        FROM hierarchy
        JOIN perch.instrument_unit child ON child.parent_id = hierarchy.id
        JOIN allowed ON allowed.id = child.id
        WHERE hierarchy.depth < v_max_depth
          AND NOT child.id = ANY(hierarchy.path)
    ), ranked_executions AS (
        SELECT execution.instrument_unit_id,
               execution.id,
               execution.start_time,
               execution.end_time,
               execution.runtime_env,
               execution.exception,
               execution.custom_json_object,
               row_number() OVER (
                   PARTITION BY execution.instrument_unit_id
                   ORDER BY execution.start_time DESC, execution.id
               ) AS execution_number
        FROM perch.instrument_execution execution
        JOIN hierarchy ON hierarchy.id = execution.instrument_unit_id
        WHERE execution.customer_id = v_customer_id
          AND (v_project_id IS NULL OR execution.project_id = v_project_id)
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
    ), execution_lists AS (
        SELECT instrument_unit_id,
               jsonb_agg(
                   jsonb_build_object(
                       'execution_number', execution_number,
                       'execution_id', id,
                       'successful', exception IS NULL,
                       'exception', exception,
                       'start_at', start_time,
                       'end_at', end_time,
                       'runtime_environment', runtime_env,
                       'statistics', NULLIF(custom_json_object->'statistics', '{}'::jsonb),
                       'details', NULLIF(
                           custom_json_object - ARRAY['statistics', 'payload', 'actor'],
                           '{}'::jsonb
                       )
                   ) ORDER BY execution_number
               ) AS executions
        FROM ranked_executions
        WHERE execution_number <= v_execution_limit
        GROUP BY instrument_unit_id
    )
    INSERT INTO pg_temp.perch_operations_nodes (
        id, parent_id, depth, sort_name, sort_type, node
    )
    SELECT unit_row.id,
           unit_row.parent_id,
           hierarchy.depth,
           unit_row.name,
           unit_row.type,
           jsonb_build_object(
               'unit_id', unit_row.id,
               'parent_unit_id', unit_row.parent_id,
               'unit_type', CASE lower(trim(unit_row.type))
                   WHEN 'g' THEN 'JOB_GROUP'
                   WHEN 'j' THEN 'JOB'
                   WHEN 't' THEN 'TASK'
                   ELSE upper(trim(unit_row.type))
               END,
               'name', unit_row.name,
               'application', unit_row.application_name,
               'system', unit_row.system_name,
               'workload_category', v_workload_category,
               'executions', COALESCE(execution_lists.executions, '[]'::jsonb),
               'children', '[]'::jsonb
           )
    FROM hierarchy
    JOIN perch.instrument_unit unit_row ON unit_row.id = hierarchy.id
    LEFT JOIN execution_lists ON execution_lists.instrument_unit_id = unit_row.id;

    GET DIAGNOSTICS v_node_count = ROW_COUNT;

    IF v_node_count > v_max_nodes THEN
        RAISE EXCEPTION 'Perch Operations hierarchy contains % nodes; maximum is %.',
            v_node_count, v_max_nodes;
    END IF;

    IF v_node_count = 0 THEN
        RETURN '[]'::json;
    END IF;

    SELECT max(depth) INTO v_depth FROM pg_temp.perch_operations_nodes;
    WHILE v_depth > 0 LOOP
        UPDATE pg_temp.perch_operations_nodes parent
        SET node = jsonb_set(parent.node, '{children}', children.nodes)
        FROM (
            SELECT child.parent_id,
                   jsonb_agg(
                       child.node
                       ORDER BY lower(child.sort_name), child.sort_type, child.id
                   ) AS nodes
            FROM pg_temp.perch_operations_nodes child
            WHERE child.depth = v_depth
            GROUP BY child.parent_id
        ) children
        WHERE parent.id = children.parent_id;
        v_depth := v_depth - 1;
    END LOOP;

    SELECT COALESCE(
        jsonb_agg(node ORDER BY lower(sort_name), sort_type, id),
        '[]'::jsonb
    )
    INTO v_data
    FROM pg_temp.perch_operations_nodes
    WHERE depth = 0;

    RETURN v_data::json;
END;
$function$;

ALTER FUNCTION perch.create_job(json) OWNER TO ea_database_owner;
ALTER FUNCTION perch.create_task(json) OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_job_by_name(json) OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_task_by_name(json) OWNER TO ea_database_owner;
ALTER FUNCTION perch.get_latest_job_executions(json) OWNER TO ea_database_owner;

GRANT EXECUTE ON FUNCTION perch.create_job(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.create_task(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_job_by_name(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_task_by_name(json) TO ea_runtime;
GRANT EXECUTE ON FUNCTION perch.get_latest_job_executions(json) TO ea_runtime;
