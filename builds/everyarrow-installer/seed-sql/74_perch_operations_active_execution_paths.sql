-- Forward-only active-execution pagination correction for issue #76.
-- Earlier hierarchy migrations remain immutable for released migration ledgers.
CREATE OR REPLACE FUNCTION perch.get_operations_hierarchy(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO perch, public
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_parent_unit_id uuid := NULLIF(NULLIF(trim(params->>'parent_unit_id'), ''), 'null')::uuid;
    v_page integer := GREATEST(1, COALESCE(NULLIF(params->>'page', '')::integer, 1));
    v_page_size integer := LEAST(200, GREATEST(1,
        COALESCE(NULLIF(params->>'page_size', '')::integer, 50)));
    v_execution_limit integer := LEAST(25, GREATEST(1,
        COALESCE(NULLIF(params->>'latest_executions_limit', '')::integer, 10)));
    v_application_name varchar := NULLIF(params->>'application_name', '');
    v_system_name varchar := NULLIF(params->>'system_name', '');
    v_name_filter varchar := NULLIF(trim(params->>'name'), '');
    v_search varchar := NULLIF(trim(params->>'search'), '');
    v_unit_type_input varchar := NULLIF(lower(trim(params->>'unit_type')), '');
    v_unit_type_filter character;
    v_sort_field varchar := COALESCE(NULLIF(lower(trim(params->>'sort_field')), ''), 'latest_run_at');
    v_sort_direction varchar := COALESCE(NULLIF(lower(trim(params->>'sort_direction')), ''), 'desc');
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_hide_internal boolean := COALESCE(
        NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_failures_only boolean := COALESCE(
        NULLIF(params->>'failures_only', '')::boolean, false);
    v_workload_category varchar := NULLIF(lower(trim(params->>'workload_category')), '');
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required for Perch Operations.';
    END IF;
    IF v_workload_category IS NOT NULL
       AND v_workload_category NOT IN ('data_pipeline', 'web_service') THEN
        RAISE EXCEPTION 'Unsupported Perch workload_category: %', v_workload_category;
    END IF;
    IF v_sort_field NOT IN ('name', 'application_name', 'system_name', 'unit_type', 'latest_run_at') THEN
        RAISE EXCEPTION 'Unsupported Perch Operations sort_field: %', v_sort_field;
    END IF;
    IF v_sort_direction NOT IN ('asc', 'desc') THEN
        RAISE EXCEPTION 'Unsupported Perch Operations sort_direction: %', v_sort_direction;
    END IF;

    IF v_unit_type_input IS NOT NULL THEN
        v_unit_type_filter := CASE replace(v_unit_type_input, '_', ' ')
            WHEN 'g' THEN 'g'
            WHEN 'job group' THEN 'g'
            WHEN 'j' THEN 'j'
            WHEN 'job' THEN 'j'
            WHEN 't' THEN 't'
            WHEN 'task' THEN 't'
            ELSE NULL
        END;
        IF v_unit_type_filter IS NULL THEN
            RAISE EXCEPTION 'Unsupported Perch Operations unit_type: %', v_unit_type_input;
        END IF;
    END IF;

    IF v_project_id IS NOT NULL AND NOT EXISTS (
        SELECT 1
        FROM event_manager.project
        WHERE id = v_project_id
          AND customer_id = v_customer_id
    ) THEN
        RAISE EXCEPTION 'project_id does not identify a project for this customer.';
    END IF;

    IF v_parent_unit_id IS NOT NULL AND NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit
        WHERE id = v_parent_unit_id
          AND customer_id = v_customer_id
    ) THEN
        RAISE EXCEPTION 'parent_unit_id does not identify a Perch unit for this customer.';
    END IF;

    WITH RECURSIVE filtered_units AS (
        SELECT unit_row.id,
               unit_row.parent_id,
               unit_row.type,
               unit_row.name,
               unit_row.application_name,
               unit_row.system_name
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
              OR (v_workload_category = 'web_service'
                  AND (
                      lower(trim(unit_row.type)) = 'j'
                      OR lower(trim(unit_row.application_name)) NOT IN
                          ('dittoe', 'dittoe runner', 'tap', 'tap runner')
                  ))
          )
    ), scoped_executions AS (
        SELECT execution.*
        FROM perch.instrument_execution execution
        JOIN filtered_units unit_row ON unit_row.id = execution.instrument_unit_id
        WHERE execution.customer_id = v_customer_id
          AND (
              (v_project_id IS NULL AND execution.project_id IS NULL)
              OR (v_project_id IS NOT NULL
                  AND (execution.project_id = v_project_id OR execution.project_id IS NULL))
          )
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
    ), execution_paths(id, start_time, path) AS (
        SELECT scoped.instrument_unit_id,
               scoped.start_time,
               ARRAY[scoped.instrument_unit_id]
        FROM scoped_executions scoped
        UNION ALL
        SELECT parent.id,
               execution_paths.start_time,
               execution_paths.path || parent.id
        FROM execution_paths
        JOIN filtered_units child ON child.id = execution_paths.id
        JOIN filtered_units parent ON parent.id = child.parent_id
        WHERE cardinality(execution_paths.path) < 32
          AND NOT parent.id = ANY(execution_paths.path)
    ), failure_paths(id, path) AS (
        SELECT DISTINCT scoped.instrument_unit_id, ARRAY[scoped.instrument_unit_id]
        FROM scoped_executions scoped
        WHERE scoped.exception IS NOT NULL
        UNION ALL
        SELECT parent.id, failure_paths.path || parent.id
        FROM failure_paths
        JOIN filtered_units child ON child.id = failure_paths.id
        JOIN filtered_units parent ON parent.id = child.parent_id
        WHERE cardinality(failure_paths.path) < 32
          AND NOT parent.id = ANY(failure_paths.path)
    ), visible_units AS (
        SELECT filtered.*
        FROM filtered_units filtered
        WHERE EXISTS (
            SELECT 1
            FROM execution_paths active
            WHERE active.id = filtered.id
        )
          AND (
              NOT v_failures_only
              OR EXISTS (
                  SELECT 1
                  FROM failure_paths failure
                  WHERE failure.id = filtered.id
              )
          )
    ), level_units AS (
        SELECT visible.*,
               count(*) OVER () AS total_items,
               (
                   SELECT max(active.start_time)
                   FROM execution_paths active
                   WHERE active.id = visible.id
               ) AS latest_run_at
        FROM visible_units visible
        WHERE visible.parent_id IS NOT DISTINCT FROM v_parent_unit_id
          AND (v_name_filter IS NULL OR visible.name ILIKE '%' || v_name_filter || '%')
          AND (
              v_search IS NULL
              OR visible.name ILIKE '%' || v_search || '%'
              OR visible.application_name ILIKE '%' || v_search || '%'
              OR visible.system_name ILIKE '%' || v_search || '%'
              OR CASE lower(trim(visible.type))
                  WHEN 'g' THEN 'job group'
                  WHEN 'j' THEN 'job'
                  WHEN 't' THEN 'task'
                  ELSE lower(trim(visible.type))
              END ILIKE '%' || v_search || '%'
          )
          AND (v_unit_type_filter IS NULL OR lower(trim(visible.type)) = v_unit_type_filter)
    ), ordered_units AS (
        SELECT level_unit.*,
               row_number() OVER (
                   ORDER BY
                       CASE WHEN v_sort_field = 'latest_run_at' AND v_sort_direction = 'asc'
                           THEN level_unit.latest_run_at END ASC NULLS LAST,
                       CASE WHEN v_sort_field = 'latest_run_at' AND v_sort_direction = 'desc'
                           THEN level_unit.latest_run_at END DESC NULLS LAST,
                       CASE WHEN v_sort_field = 'name' AND v_sort_direction = 'asc'
                           THEN lower(level_unit.name) END ASC NULLS LAST,
                       CASE WHEN v_sort_field = 'name' AND v_sort_direction = 'desc'
                           THEN lower(level_unit.name) END DESC NULLS LAST,
                       CASE WHEN v_sort_field = 'application_name' AND v_sort_direction = 'asc'
                           THEN lower(level_unit.application_name) END ASC NULLS LAST,
                       CASE WHEN v_sort_field = 'application_name' AND v_sort_direction = 'desc'
                           THEN lower(level_unit.application_name) END DESC NULLS LAST,
                       CASE WHEN v_sort_field = 'system_name' AND v_sort_direction = 'asc'
                           THEN lower(level_unit.system_name) END ASC NULLS LAST,
                       CASE WHEN v_sort_field = 'system_name' AND v_sort_direction = 'desc'
                           THEN lower(level_unit.system_name) END DESC NULLS LAST,
                       CASE WHEN v_sort_field = 'unit_type' AND v_sort_direction = 'asc'
                           THEN CASE lower(trim(level_unit.type))
                               WHEN 'g' THEN 'job group' WHEN 'j' THEN 'job' WHEN 't' THEN 'task'
                               ELSE lower(trim(level_unit.type)) END END ASC NULLS LAST,
                       CASE WHEN v_sort_field = 'unit_type' AND v_sort_direction = 'desc'
                           THEN CASE lower(trim(level_unit.type))
                               WHEN 'g' THEN 'job group' WHEN 'j' THEN 'job' WHEN 't' THEN 'task'
                               ELSE lower(trim(level_unit.type)) END END DESC NULLS LAST,
                       level_unit.id
               ) AS sort_ordinal
        FROM level_units level_unit
    ), page_units AS (
        SELECT ordered_unit.*
        FROM ordered_units ordered_unit
        ORDER BY ordered_unit.sort_ordinal
        OFFSET (v_page - 1) * v_page_size
        LIMIT v_page_size
    ), ranked_executions AS (
        SELECT scoped.*,
               row_number() OVER (
                   PARTITION BY scoped.instrument_unit_id
                   ORDER BY scoped.start_time DESC, scoped.id
               ) AS execution_number
        FROM scoped_executions scoped
        JOIN page_units page_unit ON page_unit.id = scoped.instrument_unit_id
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
                       'messages', NULLIF(custom_json_object->'messages', 'null'::jsonb),
                       'details', NULLIF(
                           custom_json_object - ARRAY['statistics', 'messages', 'payload', 'actor'],
                           '{}'::jsonb
                       )
                   ) ORDER BY execution_number
               ) AS executions
        FROM ranked_executions
        WHERE execution_number <= v_execution_limit
        GROUP BY instrument_unit_id
    ), node_rows AS (
        SELECT page_unit.id,
               page_unit.sort_ordinal,
               jsonb_build_object(
                   'unit_id', page_unit.id,
                   'parent_unit_id', page_unit.parent_id,
                   'unit_type', CASE lower(trim(page_unit.type))
                       WHEN 'g' THEN 'JOB_GROUP'
                       WHEN 'j' THEN 'JOB'
                       WHEN 't' THEN 'TASK'
                       ELSE upper(trim(page_unit.type))
                   END,
                   'name', page_unit.name,
                   'application', page_unit.application_name,
                   'system', page_unit.system_name,
                   'workload_category', v_workload_category,
                   'has_children', EXISTS (
                       SELECT 1
                       FROM visible_units child
                       WHERE child.parent_id = page_unit.id
                   ),
                   'latest_run_at', page_unit.latest_run_at,
                   'executions', COALESCE(execution_lists.executions, '[]'::jsonb)
               ) AS node
        FROM page_units page_unit
        LEFT JOIN execution_lists ON execution_lists.instrument_unit_id = page_unit.id
    ), totals AS (
        SELECT COALESCE(max(total_items), 0)::integer AS total_items
        FROM level_units
    )
    SELECT jsonb_build_object(
        'data', COALESCE(
            jsonb_agg(node_rows.node ORDER BY node_rows.sort_ordinal)
                FILTER (WHERE node_rows.id IS NOT NULL),
            '[]'::jsonb
        ),
        'parent_unit_id', v_parent_unit_id,
        'pagination', jsonb_build_object(
            'page', v_page,
            'page_size', v_page_size,
            'total_items', totals.total_items,
            'total_pages', CASE
                WHEN totals.total_items = 0 THEN 0
                ELSE ((totals.total_items - 1) / v_page_size) + 1
            END,
            'has_previous', v_page > 1,
            'has_next', v_page * v_page_size < totals.total_items
        )
    )
    INTO v_result
    FROM totals
    LEFT JOIN node_rows ON true
    GROUP BY totals.total_items;

    RETURN v_result::json;
END;
$function$;

COMMENT ON FUNCTION perch.get_operations_hierarchy(json) IS
    'Canonical lazy Perch Operations hierarchy reader with active execution ancestry, server search, filtering, sorting, pagination, and persisted execution messages.';

ALTER FUNCTION perch.get_operations_hierarchy(json) OWNER TO ea_database_owner;
GRANT EXECUTE ON FUNCTION perch.get_operations_hierarchy(json) TO ea_runtime;

