\set ON_ERROR_STOP on

BEGIN;

ALTER TABLE pipeline.pipeline_metadata_group_schedule
    ADD COLUMN IF NOT EXISTS runner_provider varchar;

ALTER TABLE pipeline.pipeline_metadata_group_schedule
    DROP CONSTRAINT IF EXISTS pipeline_metadata_group_schedule_runner_provider_check;

ALTER TABLE pipeline.pipeline_metadata_group_schedule
    ADD CONSTRAINT pipeline_metadata_group_schedule_runner_provider_check
    CHECK (runner_provider IS NULL OR runner_provider IN ('DOCKER', 'EC2'));

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_groups_schedules_project_scoped(params json)
RETURNS jsonb
LANGUAGE plpgsql STABLE
AS $function$
BEGIN
    RETURN (
        SELECT COALESCE(jsonb_agg(jsonb_build_object(
            'id', schedule.id,
            'group_id', schedule.pmdg_id,
            'customer_id', g.customer_id,
            'project_id', g.project_id,
            'frequency', schedule.frequency,
            'start_at', schedule.start_at,
            'end_at', schedule.end_at,
            'days_of_week', schedule.days_of_week,
            'day_of_month', schedule.day_of_month,
            'month', schedule.month,
            'status', schedule.status,
            'runner_provider', schedule.runner_provider,
            'created_at', schedule.created_at,
            'updated_at', schedule.updated_at
        ) ORDER BY schedule.id), '[]'::jsonb)
        FROM pipeline.pipeline_metadata_group_schedule schedule
        JOIN pipeline.pipeline_metadata_group g ON g.id = schedule.pmdg_id
        WHERE (NULLIF(params->>'customer_id', '') IS NULL
               OR g.customer_id = (params->>'customer_id')::uuid)
          AND (NULLIF(params->>'project_id', '') IS NULL
               OR g.project_id = (params->>'project_id')::uuid)
    );
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.schedule_pipeline_metadata_group(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
DECLARE
    v_id integer;
    v_runner_provider varchar := NULLIF(upper(trim(COALESCE(
        params->>'runnerProvider', params->>'runner_provider'))), '');
BEGIN
    IF v_runner_provider IS NOT NULL AND v_runner_provider NOT IN ('DOCKER', 'EC2') THEN
        RAISE EXCEPTION 'Unsupported DITTOE runner provider; expected DOCKER or EC2';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pipeline.pipeline_metadata_group g
        WHERE g.id = NULLIF(params->>'pipelineMetadataGroupId', '')::uuid
          AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
          AND g.project_id = NULLIF(params->>'project_id', '')::uuid
    ) THEN
        RAISE EXCEPTION 'Orchestration not found in project';
    END IF;
    INSERT INTO pipeline.pipeline_metadata_group_schedule (
        pmdg_id, frequency, start_at, end_at, days_of_week,
        day_of_month, month, status, runner_provider, created_at
    ) VALUES (
        (params->>'pipelineMetadataGroupId')::uuid,
        params->>'frequency', NULLIF(params->>'startAt', '')::timestamp,
        NULLIF(params->>'endAt', '')::timestamp, params->>'daysOfWeek',
        NULLIF(params->>'dayOfMonth', '')::integer,
        NULLIF(params->>'month', '')::integer, 'ACTIVE', v_runner_provider, now()
    ) RETURNING id INTO v_id;
    RETURN jsonb_build_object(
        'id', v_id,
        'project_id', params->>'project_id',
        'runner_provider', v_runner_provider);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.update_pipeline_metadata_group_schedule(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
DECLARE
    v_runner_provider varchar := NULLIF(upper(trim(COALESCE(
        params->>'runnerProvider', params->>'runner_provider'))), '');
BEGIN
    IF v_runner_provider IS NOT NULL AND v_runner_provider NOT IN ('DOCKER', 'EC2') THEN
        RAISE EXCEPTION 'Unsupported DITTOE runner provider; expected DOCKER or EC2';
    END IF;
    UPDATE pipeline.pipeline_metadata_group_schedule schedule
    SET frequency = params->>'frequency',
        start_at = NULLIF(params->>'startAt', '')::timestamptz AT TIME ZONE 'UTC',
        end_at = NULLIF(params->>'endAt', '')::timestamp,
        days_of_week = params->>'daysOfWeek',
        day_of_month = NULLIF(params->>'dayOfMonth', '')::integer,
        month = NULLIF(params->>'month', '')::integer,
        runner_provider = CASE
            WHEN params::jsonb ? 'runnerProvider' OR params::jsonb ? 'runner_provider'
                THEN v_runner_provider
            ELSE schedule.runner_provider
        END,
        status = 'ACTIVE',
        updated_at = now()
    FROM pipeline.pipeline_metadata_group g
    WHERE schedule.id = NULLIF(params->>'scheduleId', '')::integer
      AND g.id = schedule.pmdg_id
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid
    RETURNING schedule.runner_provider INTO v_runner_provider;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Schedule not found in project';
    END IF;
    RETURN jsonb_build_object(
        'success', true,
        'project_id', params->>'project_id',
        'runner_provider', v_runner_provider);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.api_key_create(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = app_security, public
AS $function$
DECLARE
    v_principal json;
    v_principal_id uuid;
    v_customer_id uuid;
    v_credential_id uuid := COALESCE(NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_key_prefix text := NULLIF(btrim(p_data->>'key_prefix'), '');
    v_key_hash text := NULLIF(btrim(p_data->>'key_hash'), '');
    v_expires_at timestamptz := NULLIF(p_data->>'expires_at', '')::timestamptz;
    v_result json;
BEGIN
    IF v_key_prefix IS NULL OR v_key_hash IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'key_prefix and key_hash are required');
    END IF;
    IF v_expires_at IS NOT NULL
       AND (v_expires_at <= now() OR v_expires_at > now() + interval '5 hours') THEN
        RETURN json_build_object(
            'status', 'error',
            'message', 'API key expiry must be in the future and no more than 5 hours');
    END IF;

    v_principal := app_security.resolve_principal(p_data);
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_customer_id := COALESCE(
        NULLIF(p_data->>'customer_id', '')::uuid,
        NULLIF(v_principal->>'customer_id', '')::uuid);
    IF v_principal_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Active principal was not found');
    END IF;

    INSERT INTO app_security.principal_credential (
        id, principal_id, credential_type, credential_provider,
        credential_subject, name, key_prefix, key_hash, customer_id,
        expires_at, created_at, updated_at, created_by_id,
        last_updated_by_id, is_active_row, source_reference
    ) VALUES (
        v_credential_id, v_principal_id, 'api_key',
        'app_security.principal_credential', v_credential_id::text,
        p_data->>'name', v_key_prefix, v_key_hash, v_customer_id,
        v_expires_at,
        COALESCE(NULLIF(p_data->>'created_at', '')::timestamptz, now()),
        COALESCE(NULLIF(p_data->>'updated_at', '')::timestamptz, now()),
        COALESCE(NULLIF(p_data->>'created_by_id', '')::uuid, v_principal_id),
        COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, v_principal_id),
        true, 'security.access_control.api_key_create'
    )
    RETURNING json_build_object(
        'id', id,
        'principal_id', principal_id,
        'credential_type', credential_type,
        'credential_subject', credential_subject,
        'name', name,
        'key_prefix', key_prefix,
        'customer_id', customer_id,
        'expires_at', expires_at,
        'created_at', created_at,
        'updated_at', updated_at,
        'is_active_row', is_active_row
    ) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

COMMIT;
