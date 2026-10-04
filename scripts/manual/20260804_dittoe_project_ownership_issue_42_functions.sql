CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_project_scoped(params json)
RETURNS json LANGUAGE plpgsql STABLE
AS $function$
DECLARE
    v_id uuid := NULLIF(params->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_result json;
BEGIN
    IF v_id IS NULL OR v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'id, customer_id, and project_id are required';
    END IF;
    SELECT jsonb_build_object(
        'id', pm.id, 'customer_id', pm.customer_id, 'project_id', pm.project_id,
        'pipeline_metadata', CASE
        WHEN sss.id IS NULL OR tss.id IS NULL THEN pm.pipeline_metadata::jsonb
        ELSE jsonb_set(
            jsonb_set(
                pm.pipeline_metadata::jsonb,
                '{sourceResourceToProcess,server}',
                jsonb_build_object(
                    'id', scs.id, 'name', scs.name, 'type', sss.type,
                    'connectionDetails', COALESCE(scs.connection_properties, '{}'::jsonb)
                        || jsonb_build_object(
                            lower(sss.type) || 'Type',
                            regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'),
                    'additionalProperties', '{}'::jsonb),
                true),
            '{targetResourceToProcess,server}',
            jsonb_build_object(
                'id', tcs.id, 'name', tcs.name, 'type', tss.type,
                'connectionDetails', COALESCE(tcs.connection_properties, '{}'::jsonb)
                    || jsonb_build_object(
                        lower(tss.type) || 'Type',
                        regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'),
                'additionalProperties', '{}'::jsonb),
            true) END,
        'source_supported_server_id', sss.id,
        'target_supported_server_id', tss.id
    ) INTO v_result
    FROM pipeline.pipeline_metadata pm
    LEFT JOIN connector.customer_server scs ON pm.source_server_id = scs.id
    LEFT JOIN connector.customer_server tcs ON pm.target_server_id = tcs.id
    LEFT JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
    LEFT JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
    WHERE pm.id = v_id AND pm.customer_id = v_customer_id AND pm.project_id = v_project_id;
    IF v_result IS NULL THEN
        RAISE EXCEPTION 'No PipelineMetadata found in the requested project';
    END IF;
    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group_project_scoped(params json)
RETURNS jsonb LANGUAGE plpgsql STABLE
AS $function$
DECLARE
    v_mode text := COALESCE(NULLIF(params->>'include_pipeline_metadata', ''), 'none');
    v_group_id uuid := NULLIF(params->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_group jsonb;
    v_pipelines jsonb := '[]'::jsonb;
    v_dependencies jsonb := '[]'::jsonb;
BEGIN
    IF v_mode NOT IN ('none', 'names_only', 'full') THEN
        RAISE EXCEPTION 'Invalid include_pipeline_metadata value: %', v_mode;
    END IF;
    IF v_group_id IS NULL OR v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'id, customer_id, and project_id are required';
    END IF;
    SELECT jsonb_build_object(
        'id', g.id, 'customer_id', g.customer_id, 'project_id', g.project_id,
        'name', g.name, 'description', g.description,
        'is_created_by_system', g.is_created_by_system,
        'instrument_unit_id', g.instrument_unit_id,
        'created_at', g.created_at, 'updated_at', g.updated_at
    ) INTO v_group
    FROM pipeline.pipeline_metadata_group g
    WHERE g.id = v_group_id AND g.customer_id = v_customer_id AND g.project_id = v_project_id;
    IF v_group IS NULL THEN RETURN NULL; END IF;
    IF v_mode = 'none' THEN RETURN v_group; END IF;

    SELECT COALESCE(jsonb_agg(
        CASE WHEN v_mode = 'full'
            THEN (CASE WHEN sss.id IS NULL OR tss.id IS NULL
                THEN jsonb_set(pm.pipeline_metadata::jsonb, '{id}', to_jsonb(pm.id), true)
                ELSE jsonb_set(
                jsonb_set(
                    jsonb_set(
                        pm.pipeline_metadata::jsonb,
                        '{sourceResourceToProcess,server}',
                        jsonb_build_object(
                            'id', scs.id, 'name', scs.name, 'type', sss.type,
                            'connectionDetails', COALESCE(scs.connection_properties, '{}'::jsonb)
                                || jsonb_build_object(
                                    lower(sss.type) || 'Type',
                                    regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'),
                            'additionalProperties', '{}'::jsonb),
                        true),
                    '{targetResourceToProcess,server}',
                    jsonb_build_object(
                        'id', tcs.id, 'name', tcs.name, 'type', tss.type,
                        'connectionDetails', COALESCE(tcs.connection_properties, '{}'::jsonb)
                            || jsonb_build_object(
                                lower(tss.type) || 'Type',
                                regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'),
                        'additionalProperties', '{}'::jsonb),
                    true),
                '{id}', to_jsonb(pm.id), true)
                END) || jsonb_build_object('project_id', pm.project_id)
            ELSE jsonb_build_object('id', pm.id, 'name', pm.name, 'project_id', pm.project_id)
        END ORDER BY pm.name, pm.id), '[]'::jsonb)
    INTO v_pipelines
    FROM pipeline.pipeline_metadata_group_mapping mapping
    JOIN pipeline.pipeline_metadata pm
      ON pm.id = mapping.id AND pm.project_id = mapping.project_id
    LEFT JOIN connector.customer_server scs ON pm.source_server_id = scs.id
    LEFT JOIN connector.customer_server tcs ON pm.target_server_id = tcs.id
    LEFT JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
    LEFT JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
    WHERE mapping.group_id = v_group_id
      AND mapping.project_id = v_project_id
      AND COALESCE(mapping.is_deleted, false) = false;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
        'pipelineMetadataId', dependency.id,
        'dependentPipelineMetadataId', dependency.depends_on_id,
        'runOnErrors', dependency.run_on_errors
    ) ORDER BY dependency.updated_at DESC), '[]'::jsonb)
    INTO v_dependencies
    FROM pipeline.pipeline_metadata_dependency dependency
    WHERE dependency.group_id = v_group_id
      AND COALESCE(dependency.is_deleted, false) = false;
    RETURN v_group || jsonb_build_object(
        'pipelineMetadataList', v_pipelines, 'dependencies', v_dependencies);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group_instrument_unit_id_project_scoped(params json)
RETURNS json LANGUAGE plpgsql STABLE
AS $function$
DECLARE v_result json;
BEGIN
    SELECT json_build_object('instrument_unit_id', g.instrument_unit_id, 'project_id', g.project_id)
    INTO v_result
    FROM pipeline.pipeline_metadata_group g
    WHERE g.id = NULLIF(params->>'id', '')::uuid
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid;
    RETURN COALESCE(v_result, '{}'::json);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_groups_schedules_project_scoped(params json)
RETURNS jsonb LANGUAGE plpgsql STABLE
AS $function$
BEGIN
    RETURN (
        SELECT COALESCE(jsonb_agg(jsonb_build_object(
            'id', schedule.id, 'group_id', schedule.pmdg_id,
            'customer_id', g.customer_id, 'project_id', g.project_id,
            'frequency', schedule.frequency, 'start_at', schedule.start_at,
            'end_at', schedule.end_at, 'days_of_week', schedule.days_of_week,
            'day_of_month', schedule.day_of_month, 'month', schedule.month,
            'status', schedule.status, 'created_at', schedule.created_at,
            'updated_at', schedule.updated_at
        ) ORDER BY schedule.id), '[]'::jsonb)
        FROM pipeline.pipeline_metadata_group_schedule schedule
        JOIN pipeline.pipeline_metadata_group g ON g.id = schedule.pmdg_id
        WHERE (NULLIF(params->>'customer_id', '') IS NULL OR g.customer_id = (params->>'customer_id')::uuid)
          AND (NULLIF(params->>'project_id', '') IS NULL OR g.project_id = (params->>'project_id')::uuid)
    );
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata(params json)
RETURNS json LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_project_scoped(params); $$;
CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group(params json)
RETURNS jsonb LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_group_project_scoped(params); $$;
CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group_instrument_unit_id(params json)
RETURNS json LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_group_instrument_unit_id_project_scoped(params); $$;
CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_groups_schedules(params json)
RETURNS jsonb LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_groups_schedules_project_scoped(params); $$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_insert(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'event_manager', 'public'
AS $function$
DECLARE
    v_rows jsonb := CASE WHEN jsonb_typeof(p_data::jsonb) = 'array'
        THEN p_data::jsonb ELSE jsonb_build_array(p_data::jsonb) END;
    v_row jsonb;
BEGIN
    IF jsonb_array_length(v_rows) > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;
    FOR v_row IN SELECT value FROM jsonb_array_elements(v_rows) LOOP
        IF NULLIF(v_row->>'customer_id', '') IS NULL OR NULLIF(v_row->>'project_id', '') IS NULL THEN
            RETURN json_build_object('status', 'error', 'message', 'customer_id and project_id are required');
        END IF;
        INSERT INTO pipeline.pipeline_metadata (
            id, customer_id, project_id, name, created_at, updated_at,
            pipeline_metadata, source_server_id, target_server_id
        ) VALUES (
            COALESCE(NULLIF(v_row->>'id', '')::uuid, gen_random_uuid()),
            (v_row->>'customer_id')::uuid, (v_row->>'project_id')::uuid,
            NULLIF(v_row->>'name', ''),
            COALESCE(NULLIF(v_row->>'created_at', '')::timestamp, now()),
            COALESCE(NULLIF(v_row->>'updated_at', '')::timestamp, now()),
            COALESCE((v_row->'pipeline_metadata')::json, '{}'::json),
            NULLIF(v_row->>'source_server_id', '')::integer,
            NULLIF(v_row->>'target_server_id', '')::integer
        );
    END LOOP;
    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION WHEN OTHERS THEN RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_select_one(p_data json)
RETURNS json LANGUAGE sql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $$
    SELECT row_to_json(metadata_row) FROM (
        SELECT id, customer_id, project_id, name, created_at, updated_at,
               pipeline_metadata, source_server_id, target_server_id
        FROM pipeline.pipeline_metadata
        WHERE id = NULLIF(p_data->>'id', '')::uuid
          AND customer_id = NULLIF(p_data->>'customer_id', '')::uuid
          AND project_id = NULLIF(p_data->>'project_id', '')::uuid
    ) metadata_row;
$$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_update(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_updated integer;
BEGIN
    IF NULLIF(p_data->>'id', '') IS NULL OR NULLIF(p_data->>'customer_id', '') IS NULL
       OR NULLIF(p_data->>'project_id', '') IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'id, customer_id, and project_id are required');
    END IF;
    UPDATE pipeline.pipeline_metadata metadata_row
    SET name = CASE WHEN p_data::jsonb ? 'name' THEN NULLIF(p_data->>'name', '') ELSE metadata_row.name END,
        pipeline_metadata = CASE WHEN p_data::jsonb ? 'pipeline_metadata'
            THEN (p_data::jsonb->'pipeline_metadata')::json ELSE metadata_row.pipeline_metadata END,
        source_server_id = CASE WHEN p_data::jsonb ? 'source_server_id'
            THEN NULLIF(p_data->>'source_server_id', '')::integer ELSE metadata_row.source_server_id END,
        target_server_id = CASE WHEN p_data::jsonb ? 'target_server_id'
            THEN NULLIF(p_data->>'target_server_id', '')::integer ELSE metadata_row.target_server_id END,
        updated_at = now()
    WHERE metadata_row.id = (p_data->>'id')::uuid
      AND metadata_row.customer_id = (p_data->>'customer_id')::uuid
      AND metadata_row.project_id = (p_data->>'project_id')::uuid;
    GET DIAGNOSTICS v_updated = ROW_COUNT;
    RETURN CASE WHEN v_updated = 1 THEN json_build_object('status', 'success', 'updated', true)
        ELSE json_build_object('status', 'error', 'message', 'Pipeline not found in project') END;
EXCEPTION WHEN OTHERS THEN RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_delete(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_deleted integer;
BEGIN
    DELETE FROM pipeline.pipeline_metadata metadata_row
    WHERE metadata_row.id = NULLIF(p_data->>'id', '')::uuid
      AND metadata_row.customer_id = NULLIF(p_data->>'customer_id', '')::uuid
      AND metadata_row.project_id = NULLIF(p_data->>'project_id', '')::uuid;
    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RETURN CASE WHEN v_deleted = 1 THEN json_build_object('status', 'success', 'deleted', true)
        ELSE json_build_object('status', 'error', 'message', 'Pipeline not found in project') END;
EXCEPTION WHEN OTHERS THEN RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_insert(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_id uuid := COALESCE(NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
BEGIN
    IF NULLIF(p_data->>'customer_id', '') IS NULL OR NULLIF(p_data->>'project_id', '') IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id and project_id are required');
    END IF;
    INSERT INTO pipeline.pipeline_metadata_group (
        id, name, description, customer_id, project_id, created_at, updated_at,
        is_created_by_system, instrument_unit_id
    ) VALUES (
        v_id, NULLIF(p_data->>'name', ''), NULLIF(p_data->>'description', ''),
        (p_data->>'customer_id')::uuid, (p_data->>'project_id')::uuid,
        now(), now(), COALESCE(NULLIF(p_data->>'is_created_by_system', '')::boolean, false),
        NULLIF(p_data->>'instrument_unit_id', '')::uuid
    );
    RETURN json_build_object('status', 'success', 'id', v_id, 'project_id', p_data->>'project_id');
EXCEPTION WHEN OTHERS THEN RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_select_one(p_data json)
RETURNS json LANGUAGE sql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $$
    SELECT row_to_json(group_row) FROM (
        SELECT id, name, description, customer_id, project_id, created_at, updated_at,
               is_created_by_system, instrument_unit_id
        FROM pipeline.pipeline_metadata_group
        WHERE id = NULLIF(p_data->>'id', '')::uuid
          AND customer_id = NULLIF(p_data->>'customer_id', '')::uuid
          AND project_id = NULLIF(p_data->>'project_id', '')::uuid
    ) group_row;
$$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_update(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_updated integer;
BEGIN
    UPDATE pipeline.pipeline_metadata_group group_row
    SET name = CASE WHEN p_data::jsonb ? 'name' THEN NULLIF(p_data->>'name', '') ELSE group_row.name END,
        description = CASE WHEN p_data::jsonb ? 'description' THEN NULLIF(p_data->>'description', '') ELSE group_row.description END,
        updated_at = now()
    WHERE group_row.id = NULLIF(p_data->>'id', '')::uuid
      AND group_row.customer_id = NULLIF(p_data->>'customer_id', '')::uuid
      AND group_row.project_id = NULLIF(p_data->>'project_id', '')::uuid;
    GET DIAGNOSTICS v_updated = ROW_COUNT;
    RETURN CASE WHEN v_updated = 1 THEN json_build_object('status', 'success', 'updated', true)
        ELSE json_build_object('status', 'error', 'message', 'Orchestration not found in project') END;
EXCEPTION WHEN OTHERS THEN RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_mapping_insert(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $function$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pipeline.pipeline_metadata_group g
        JOIN pipeline.pipeline_metadata pm
          ON pm.id = NULLIF(p_data->>'id', '')::uuid
         AND pm.project_id = g.project_id AND pm.customer_id = g.customer_id
        WHERE g.id = NULLIF(p_data->>'group_id', '')::uuid
          AND g.project_id = NULLIF(p_data->>'project_id', '')::uuid
          AND g.customer_id = NULLIF(p_data->>'customer_id', '')::uuid
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Group and pipeline must belong to the requested project');
    END IF;
    INSERT INTO pipeline.pipeline_metadata_group_mapping (group_id, id, project_id, updated_at, is_deleted)
    VALUES ((p_data->>'group_id')::uuid, (p_data->>'id')::uuid,
            (p_data->>'project_id')::uuid, now(),
            COALESCE(NULLIF(p_data->>'is_deleted', '')::boolean, false))
    ON CONFLICT (group_id, id) DO UPDATE
    SET project_id = EXCLUDED.project_id, updated_at = now(), is_deleted = EXCLUDED.is_deleted;
    RETURN json_build_object('status', 'success');
EXCEPTION WHEN OTHERS THEN RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_mapping_update(p_data json)
RETURNS json LANGUAGE sql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $$ SELECT pipeline.pipeline_metadata_group_mapping_insert(p_data); $$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_mapping_delete(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_deleted integer;
BEGIN
    DELETE FROM pipeline.pipeline_metadata_group_mapping mapping
    USING pipeline.pipeline_metadata_group g
    WHERE mapping.group_id = NULLIF(p_data->>'group_id', '')::uuid
      AND mapping.id = NULLIF(p_data->>'id', '')::uuid
      AND mapping.project_id = NULLIF(p_data->>'project_id', '')::uuid
      AND g.id = mapping.group_id AND g.project_id = mapping.project_id
      AND g.customer_id = NULLIF(p_data->>'customer_id', '')::uuid;
    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RETURN json_build_object('status', 'success', 'deleted', v_deleted = 1);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.delete_orchestration(params json)
RETURNS json LANGUAGE plpgsql
AS $function$
DECLARE
    v_group_id uuid := NULLIF(params->>'id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_deleted_count integer;
BEGIN
    IF v_group_id IS NULL OR v_project_id IS NULL OR v_customer_id IS NULL THEN
        RAISE EXCEPTION 'id, customer_id, and project_id are required';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pipeline.pipeline_metadata_group g
        WHERE g.id = v_group_id AND g.project_id = v_project_id AND g.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('success', false, 'deleted', false, 'error', 'Orchestration not found in project');
    END IF;
    DELETE FROM pipeline.pipeline_metadata_status WHERE group_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_dependency WHERE group_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_group_schedule WHERE pmdg_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_group_notifications WHERE pmdg_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_group_mapping
    WHERE group_id = v_group_id AND project_id = v_project_id;
    DELETE FROM pipeline.pipeline_metadata_group
    WHERE id = v_group_id AND project_id = v_project_id AND customer_id = v_customer_id;
    GET DIAGNOSTICS v_deleted_count = ROW_COUNT;
    RETURN json_build_object('success', true, 'deleted', v_deleted_count = 1,
                             'id', v_group_id, 'project_id', v_project_id);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_delete(p_data json)
RETURNS json LANGUAGE sql AS $$ SELECT pipeline.delete_orchestration(p_data); $$;

CREATE OR REPLACE FUNCTION pipeline.schedule_pipeline_metadata_group(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
DECLARE v_id integer;
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pipeline.pipeline_metadata_group g
        WHERE g.id = NULLIF(params->>'pipelineMetadataGroupId', '')::uuid
          AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
          AND g.project_id = NULLIF(params->>'project_id', '')::uuid
    ) THEN RAISE EXCEPTION 'Orchestration not found in project'; END IF;
    INSERT INTO pipeline.pipeline_metadata_group_schedule (
        pmdg_id, frequency, start_at, end_at, days_of_week,
        day_of_month, month, status, created_at
    ) VALUES (
        (params->>'pipelineMetadataGroupId')::uuid, params->>'frequency',
        NULLIF(params->>'startAt', '')::timestamp, NULLIF(params->>'endAt', '')::timestamp,
        params->>'daysOfWeek', NULLIF(params->>'dayOfMonth', '')::integer,
        NULLIF(params->>'month', '')::integer, 'ACTIVE', now()
    ) RETURNING id INTO v_id;
    RETURN jsonb_build_object('id', v_id, 'project_id', params->>'project_id');
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.update_pipeline_metadata_group_schedule(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
BEGIN
    UPDATE pipeline.pipeline_metadata_group_schedule schedule
    SET frequency = params->>'frequency',
        start_at = NULLIF(params->>'startAt', '')::timestamptz AT TIME ZONE 'UTC',
        end_at = NULLIF(params->>'endAt', '')::timestamp,
        days_of_week = params->>'daysOfWeek',
        day_of_month = NULLIF(params->>'dayOfMonth', '')::integer,
        month = NULLIF(params->>'month', '')::integer,
        status = 'ACTIVE', updated_at = now()
    FROM pipeline.pipeline_metadata_group g
    WHERE schedule.id = NULLIF(params->>'scheduleId', '')::integer
      AND g.id = schedule.pmdg_id
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid;
    IF NOT FOUND THEN RAISE EXCEPTION 'Schedule not found in project'; END IF;
    RETURN jsonb_build_object('success', true, 'project_id', params->>'project_id');
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.delete_pipeline_metadata_group_schedule(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
BEGIN
    DELETE FROM pipeline.pipeline_metadata_group_schedule schedule
    USING pipeline.pipeline_metadata_group g
    WHERE schedule.id = NULLIF(params->>'scheduleId', '')::integer
      AND g.id = schedule.pmdg_id
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid;
    IF NOT FOUND THEN RAISE EXCEPTION 'Schedule not found in project'; END IF;
    RETURN jsonb_build_object('success', true, 'project_id', params->>'project_id');
END;
$function$;
