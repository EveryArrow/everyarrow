-- Apply after the Foundry surface migrations. Existing published routes remain active until regeneration.
BEGIN;

CREATE OR REPLACE FUNCTION event_manager.foundry_route_segment(value text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT AS $$
    SELECT btrim(regexp_replace(lower(btrim(value)), '[^a-z0-9]+', '-', 'g'), '-');
$$;

CREATE OR REPLACE FUNCTION event_manager.foundry_rename(p_data json, p_scope text) RETURNS json
LANGUAGE plpgsql AS $$
DECLARE
    v_project_id uuid := COALESCE(NULLIF(p_data->>'project_id',''),NULLIF(p_data->>'id',''))::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id','')::uuid;
    v_surface_id uuid := NULLIF(p_data->>'surface_id','')::uuid;
    v_name text := NULLIF(btrim(p_data->>'name'),'');
    v_project_name text;
    v_old_name text;
    v_old_prefix text;
    v_new_prefix text;
    v_changes jsonb := '[]'::jsonb;
    v_result jsonb;
    v_has_surfaces boolean;
    v_row record;
BEGIN
    IF p_scope IS NULL OR p_scope NOT IN ('project','surface') OR v_name IS NULL THEN
        RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Enter a name containing letters or digits.';
    END IF;
    PERFORM pg_advisory_xact_lock(746321908113::bigint);
    SELECT name INTO v_project_name FROM event_manager.project
      WHERE id=v_project_id AND customer_id=v_customer_id AND status='ACTIVE' FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Active project not found.'; END IF;
    SELECT EXISTS(SELECT 1 FROM event_manager.foundry_project_profile WHERE project_id=v_project_id) INTO v_has_surfaces;
    IF (p_scope='surface' OR v_has_surfaces) AND event_manager.foundry_route_segment(v_name)='' THEN
        RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Enter a name containing letters or digits.';
    END IF;
    v_old_name := v_project_name;
    IF p_scope='surface' THEN
        SELECT name INTO v_old_name FROM event_manager.foundry_project_profile
          WHERE project_id=v_project_id AND surface_id=v_surface_id FOR UPDATE;
        IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='API surface not found.'; END IF;
        IF EXISTS(SELECT 1 FROM event_manager.foundry_project_profile WHERE project_id=v_project_id
            AND surface_id<>v_surface_id AND event_manager.foundry_route_segment(name)=event_manager.foundry_route_segment(v_name)) THEN
            RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='API surface name conflicts with an existing route. Choose a different name.';
        END IF;
    ELSE
        IF v_has_surfaces AND EXISTS(SELECT 1 FROM event_manager.project p JOIN event_manager.foundry_project_profile fp ON fp.project_id=p.id
            WHERE p.id<>v_project_id AND p.status='ACTIVE'
            AND event_manager.foundry_route_segment(p.name)=event_manager.foundry_route_segment(v_name)) THEN
            RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Project name conflicts with an existing API route. Choose a different name.';
        END IF;
    END IF;
    IF event_manager.foundry_route_segment(v_old_name)<>event_manager.foundry_route_segment(v_name) THEN
        FOR v_row IN SELECT pe.http_method,pe.route_path,fp.name AS surface_name
            FROM event_manager.project_endpoint pe JOIN event_manager.foundry_project_profile fp
              ON fp.project_id=pe.project_id AND fp.surface_id=pe.surface_id
            WHERE pe.project_id=v_project_id AND (p_scope='project' OR pe.surface_id=v_surface_id)
            ORDER BY pe.id
        LOOP
            v_old_prefix := '/'||event_manager.foundry_route_segment(v_project_name)||'/'||event_manager.foundry_route_segment(v_row.surface_name);
            v_new_prefix := '/'||event_manager.foundry_route_segment(CASE WHEN p_scope='project' THEN v_name ELSE v_project_name END)
                ||'/'||event_manager.foundry_route_segment(CASE WHEN p_scope='surface' THEN v_name ELSE v_row.surface_name END);
            IF left(v_row.route_path,length(v_old_prefix)+1)<>v_old_prefix||'/' THEN
                RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Regenerate this API surface before renaming it again.';
            END IF;
            v_changes := v_changes || jsonb_build_array(jsonb_build_object('method',v_row.http_method,
                'old_url',v_row.route_path,'new_url',v_new_prefix||substr(v_row.route_path,length(v_old_prefix)+1)));
        END LOOP;
    END IF;
    v_result := jsonb_build_object('id',CASE WHEN p_scope='surface' THEN v_surface_id ELSE v_project_id END,
        'project_id',v_project_id,'surface_id',v_surface_id,'name',v_name,'old_name',v_old_name,
        'status','ACTIVE','route_changes',v_changes);
    IF COALESCE((p_data->>'preview')::boolean,false) THEN RETURN v_result::json; END IF;
    IF jsonb_array_length(v_changes)>0 AND
       (COALESCE((p_data->>'confirmed')::boolean,false) IS NOT TRUE
        OR p_data->>'expected_name' IS DISTINCT FROM v_old_name
        OR p_data::jsonb->'expected_route_changes' IS DISTINCT FROM v_changes) THEN
        RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Review the current route changes and confirm the rename.';
    END IF;
    IF p_scope='surface' THEN
        UPDATE event_manager.foundry_project_profile SET name=v_name,updated_at=now()
          WHERE project_id=v_project_id AND surface_id=v_surface_id;
    ELSE
        UPDATE event_manager.project SET name=v_name,updated_at=now() WHERE id=v_project_id;
    END IF;
    RETURN v_result::json;
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.project_update(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER SET search_path TO event_manager,public AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id','')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id','')::uuid;
    v_result json;
    v_rename json;
BEGIN
    IF NULLIF(btrim(p_data->>'name'),'') IS NOT NULL THEN
        IF v_id IS NULL THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Project id is required.'; END IF;
        v_rename := event_manager.foundry_rename(jsonb_set(p_data::jsonb,'{project_id}',to_jsonb(v_id))::json,'project');
        IF COALESCE((p_data->>'preview')::boolean,false) THEN RETURN v_rename; END IF;
    END IF;
    UPDATE event_manager.project SET
        description=CASE WHEN p_data::jsonb ? 'description' THEN NULLIF(btrim(p_data->>'description'),'') ELSE description END,
        updated_at=now()
      WHERE id=v_id AND customer_id=v_customer_id AND status='ACTIVE'
      RETURNING row_to_json(project) INTO v_result;
    RETURN COALESCE(v_result,json_build_object('status','error','message','Active project not found'));
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;
COMMIT;
