-- EveryArrow/ea-internals#122. Keep the two-argument helper private.
BEGIN;
CREATE OR REPLACE FUNCTION event_manager.foundry_surface_rename(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO event_manager, public AS $$
DECLARE
    v_result json;
    v_description text;
BEGIN
    v_result := event_manager.foundry_rename(p_data, 'surface');
    IF NOT COALESCE((p_data->>'preview')::boolean, false) AND p_data::jsonb ? 'description' THEN
        v_description := COALESCE(btrim(p_data->>'description'), '');
        UPDATE event_manager.foundry_project_profile
        SET description=v_description, updated_at=now()
        WHERE project_id=(p_data->>'project_id')::uuid AND surface_id=(p_data->>'surface_id')::uuid;
        IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='API surface not found.'; END IF;
        v_result := (v_result::jsonb || jsonb_build_object('description', v_description))::json;
    END IF;
    RETURN v_result;
END;
$$;
REVOKE ALL ON FUNCTION event_manager.foundry_surface_rename(json) FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname='ea_runtime') THEN
        GRANT EXECUTE ON FUNCTION event_manager.foundry_surface_rename(json) TO ea_runtime;
    END IF;
END $$;
COMMIT;
