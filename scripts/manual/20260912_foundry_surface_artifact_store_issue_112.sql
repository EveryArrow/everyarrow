CREATE OR REPLACE FUNCTION event_manager.project_artifact_store(p_data json)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = event_manager, public
AS $function$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_surface_id uuid := NULLIF(p_data->>'surface_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_artifact_type text := NULLIF(trim(p_data->>'artifact_type'), '');
    v_content jsonb := p_data::jsonb->'content';
    v_storage_reference text := NULLIF(trim(p_data->>'storage_reference'), '');
    v_content_sha256 text;
    v_version_number integer;
    v_existing event_manager.project_artifact%ROWTYPE;
    v_inserted event_manager.project_artifact%ROWTYPE;
BEGIN
    IF v_project_id IS NULL OR v_artifact_type IS NULL THEN
        RAISE EXCEPTION 'project_id and artifact_type are required';
    END IF;
    IF NOT (p_data::jsonb ? 'content') AND v_storage_reference IS NULL THEN
        RAISE EXCEPTION 'content or storage_reference is required';
    END IF;

    PERFORM 1
    FROM event_manager.project project_row
    WHERE project_row.id = v_project_id
      AND (v_customer_id IS NULL OR project_row.customer_id = v_customer_id)
    FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Foundry project not found or not owned by customer: %', v_project_id;
    END IF;

    IF v_surface_id IS NULL AND COALESCE(NULLIF(p_data->>'producer', ''), 'foundry-plugin') = 'foundry-plugin'
       AND v_artifact_type IN ('service_registry', 'postman_collection') THEN
        RAISE EXCEPTION 'surface_id is required for Foundry API artifacts';
    END IF;
    IF v_surface_id IS NOT NULL THEN
        PERFORM 1 FROM event_manager.foundry_project_profile
        WHERE project_id = v_project_id AND surface_id = v_surface_id FOR UPDATE;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Surface not found in project';
        END IF;
    END IF;
    v_content_sha256 := encode(
        sha256(convert_to(
            CASE
                WHEN p_data::jsonb ? 'content' THEN v_content::text
                ELSE to_jsonb(v_storage_reference)::text
            END,
            'UTF8'
        )),
        'hex'
    );

    SELECT artifact.*
    INTO v_existing
    FROM event_manager.project_artifact artifact
    WHERE artifact.project_id = v_project_id
      AND artifact.surface_id IS NOT DISTINCT FROM v_surface_id
      AND artifact.artifact_type = v_artifact_type
      AND artifact.content_sha256 = v_content_sha256;

    IF FOUND THEN
        RETURN jsonb_build_object(
            'id', v_existing.id,
            'project_id', v_existing.project_id,
            'surface_id', v_existing.surface_id,
            'artifact_type', v_existing.artifact_type,
            'version_number', v_existing.version_number,
            'content_sha256', v_existing.content_sha256,
            'reused', true
        );
    END IF;

    SELECT COALESCE(max(artifact.version_number), 0) + 1
    INTO v_version_number
    FROM event_manager.project_artifact artifact
    WHERE artifact.project_id = v_project_id
      AND artifact.surface_id IS NOT DISTINCT FROM v_surface_id
      AND artifact.artifact_type = v_artifact_type;

    INSERT INTO event_manager.project_artifact (
        id, project_id, surface_id, artifact_type, version_number, content_sha256,
        lifecycle_state, producer, provenance, metadata, storage_reference,
        content, created_at, updated_at
    ) VALUES (
        gen_random_uuid(),
        v_project_id,
        v_surface_id,
        v_artifact_type,
        v_version_number,
        v_content_sha256,
        COALESCE(NULLIF(p_data->>'lifecycle_state', ''), 'GENERATED'),
        COALESCE(NULLIF(p_data->>'producer', ''), 'foundry-plugin'),
        COALESCE(NULLIF(p_data->>'provenance', ''), 'GENERATED'),
        COALESCE(p_data::jsonb->'metadata', '{}'::jsonb),
        v_storage_reference,
        CASE WHEN p_data::jsonb ? 'content' THEN v_content ELSE NULL END,
        now(),
        now()
    )
    RETURNING * INTO v_inserted;

    RETURN jsonb_build_object(
        'id', v_inserted.id,
        'project_id', v_inserted.project_id,
        'surface_id', v_inserted.surface_id,
        'artifact_type', v_inserted.artifact_type,
        'version_number', v_inserted.version_number,
        'content_sha256', v_inserted.content_sha256,
        'reused', false
    );
END;
$function$;
CREATE OR REPLACE FUNCTION event_manager.project_artifact_insert(p_data json)
RETURNS json
LANGUAGE sql
AS $$ SELECT event_manager.project_artifact_store(p_data)::json; $$;

CREATE OR REPLACE FUNCTION event_manager.project_artifact_update(p_data json)
RETURNS json
LANGUAGE plpgsql
AS $function$
BEGIN
    RAISE EXCEPTION 'Foundry artifact versions are immutable; store a new version instead';
END;
$function$;

CREATE OR REPLACE FUNCTION event_manager.project_artifact_delete(p_data json)
RETURNS json
LANGUAGE plpgsql
AS $function$
BEGIN
    RAISE EXCEPTION 'Foundry artifact history cannot be deleted through the artifact service';
END;
$function$;

