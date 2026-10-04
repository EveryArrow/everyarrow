\set ON_ERROR_STOP on
-- Shared connections remain customer-owned; project usage comes from actual consumers.
BEGIN;
ALTER TABLE connector.customer_server ADD COLUMN IF NOT EXISTS verified_database_identity jsonb;

CREATE OR REPLACE FUNCTION connector.invalidate_database_identity() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF NEW.supported_server_id IS DISTINCT FROM OLD.supported_server_id
       OR NEW.connection_properties->'host' IS DISTINCT FROM OLD.connection_properties->'host'
       OR NEW.connection_properties->'port' IS DISTINCT FROM OLD.connection_properties->'port'
       OR NEW.connection_properties->'database' IS DISTINCT FROM OLD.connection_properties->'database' THEN
        NEW.verified_database_identity := NULL;
    END IF;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS invalidate_database_identity ON connector.customer_server;
CREATE TRIGGER invalidate_database_identity BEFORE UPDATE OF connection_properties,supported_server_id
ON connector.customer_server FOR EACH ROW EXECUTE FUNCTION connector.invalidate_database_identity();

-- Historical associations no longer own or remove a surface's connection reference.
DROP TRIGGER IF EXISTS guard_project_connection_removal ON event_manager.project_connection;

CREATE OR REPLACE FUNCTION event_manager.guard_saved_connection_removal() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, event_manager, pg_temp AS $$
BEGIN
    PERFORM 1 FROM event_manager.project p WHERE p.status='ACTIVE' AND (
        EXISTS (SELECT 1 FROM event_manager.foundry_project_profile fp
                WHERE fp.project_id=p.id AND fp.customer_server_id=OLD.id)
        OR EXISTS (SELECT 1 FROM pipeline.pipeline_metadata pm WHERE pm.project_id=p.id
                   AND (pm.source_server_id=OLD.id OR pm.target_server_id=OLD.id))) FOR SHARE;
    IF FOUND THEN
        RAISE EXCEPTION USING ERRCODE='23503', MESSAGE='Archive all referencing projects before deleting this connection.';
    END IF;
    RETURN OLD;
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.guard_project_connection_restore() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, event_manager, pg_temp AS $$
BEGIN
    IF NEW.status='ACTIVE' AND OLD.status IS DISTINCT FROM NEW.status AND (
        EXISTS (SELECT 1 FROM event_manager.foundry_project_profile fp
                WHERE fp.project_id=NEW.id AND fp.customer_server_id IS NULL)
        OR EXISTS (SELECT 1 FROM pipeline.pipeline_metadata pm WHERE pm.project_id=NEW.id AND (
            (pm.source_server_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM connector.customer_server cs WHERE cs.id=pm.source_server_id))
            OR (pm.target_server_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM connector.customer_server cs WHERE cs.id=pm.target_server_id))))) THEN
        RAISE EXCEPTION USING ERRCODE='23503', MESSAGE='Replace missing project connections before restoring the project.';
    END IF;
    RETURN NEW;
END;
$$;
CREATE OR REPLACE FUNCTION event_manager.project_connection_select_by_project_id(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, event_manager, connector, pg_temp AS $$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM event_manager.project WHERE id=v_project_id AND customer_id=v_customer_id) THEN
        RETURN json_build_object('status','error','message','Project not found');
    END IF;
    WITH used_connections AS (
        SELECT customer_server_id AS id FROM event_manager.foundry_project_profile WHERE project_id=v_project_id
        UNION SELECT source_server_id FROM pipeline.pipeline_metadata WHERE project_id=v_project_id
        UNION SELECT target_server_id FROM pipeline.pipeline_metadata WHERE project_id=v_project_id
    )
    SELECT COALESCE(json_agg(json_build_object(
        'id', cs.id::text, 'project_id', v_project_id, 'customer_server_id', cs.id,
        'connection_name', cs.name, 'supported_server_id', cs.supported_server_id,
        'server_name', ss.name, 'server_type', ss.type, 'status', 'ACTIVE',
        'provenance', 'REUSED', 'created_at', cs.created_at, 'updated_at', cs.updated_at
    ) ORDER BY lower(cs.name),cs.id),'[]'::json) INTO v_result
    FROM used_connections used JOIN connector.customer_server cs ON cs.id=used.id
    JOIN connector.supported_servers ss ON ss.id=cs.supported_server_id
    WHERE cs.customer_id=v_customer_id;
    RETURN v_result;
END;
$$;
CREATE OR REPLACE FUNCTION event_manager.project_connection_copy(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'connector', 'public'
    AS $$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_source_id integer := NULLIF(p_data->>'source_customer_server_id', '')::integer;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := COALESCE(
        NULLIF(p_data#>>'{_security,principal_id}', '')::uuid,
        NULLIF(p_data->>'principal_id', '')::uuid,
        NULLIF(p_data->>'associated_by_principal_id', '')::uuid
    );
    v_replacements jsonb := COALESCE(p_data::jsonb->'replacement_properties', '{}'::jsonb);
    v_source connector.customer_server%ROWTYPE;
    v_protected_keys text[] := ARRAY[]::text[];
    v_key text;
    v_new_connection_id integer;
BEGIN
    IF v_project_id IS NULL OR v_source_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id, source_customer_server_id, and customer_id are required');
    END IF;
    IF jsonb_typeof(v_replacements) <> 'object' THEN
        RETURN json_build_object('status', 'error', 'message', 'replacement_properties must be a JSON object');
    END IF;
    IF COALESCE(NULLIF(p_data->>'protected_values_encrypted', '')::boolean, false) IS NOT TRUE THEN
        RETURN json_build_object('status', 'error', 'message', 'Protected replacements must be prepared by the Event Manager service');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project p
        WHERE p.id = v_project_id
          AND p.customer_id = v_customer_id
          AND p.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project not found');
    END IF;

    SELECT cs.* INTO v_source
    FROM connector.customer_server cs
    WHERE cs.id = v_source_id
      AND cs.customer_id = v_customer_id;
    IF v_source.id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Source connection not found');
    END IF;

    SELECT COALESCE(array_agg(DISTINCT protected_key), ARRAY[]::text[])
    INTO v_protected_keys
    FROM (
        SELECT ssp.property_key::text AS protected_key
        FROM connector.supported_server_properties ssp
        WHERE ssp.supported_server_id = v_source.supported_server_id
          AND (ssp.is_protected OR lower(ssp.property_key) IN ('host', 'username', 'user', 'password'))
          AND (COALESCE(v_source.connection_properties, '{}'::jsonb) ? ssp.property_key OR ssp.is_required)
        UNION
        SELECT source_key
        FROM jsonb_object_keys(COALESCE(v_source.connection_properties, '{}'::jsonb)) AS source_key
        WHERE lower(source_key) IN ('host', 'username', 'user', 'password')
    ) protected;

    FOREACH v_key IN ARRAY v_protected_keys LOOP
        IF NOT (v_replacements ? v_key)
           OR v_replacements->v_key IS NULL
           OR v_replacements->v_key = 'null'::jsonb
           OR (jsonb_typeof(v_replacements->v_key) = 'string' AND btrim(v_replacements->>v_key) = '') THEN
            RETURN json_build_object('status', 'error', 'message', 'Explicit replacement is required for protected property: ' || v_key);
        END IF;
    END LOOP;

    FOR v_key IN SELECT jsonb_object_keys(v_replacements) LOOP
        IF NOT (v_key = ANY(v_protected_keys)) THEN
            RETURN json_build_object('status', 'error', 'message', 'replacement_properties may contain only protected properties: ' || v_key);
        END IF;
    END LOOP;

    LOCK TABLE connector.customer_server IN SHARE ROW EXCLUSIVE MODE;
    SELECT COALESCE(MAX(id), 0) + 1 INTO v_new_connection_id FROM connector.customer_server;

    INSERT INTO connector.customer_server (
        id, created_at, updated_at, customer_id,
        connection_properties, supported_server_id, name
    ) VALUES (
        v_new_connection_id, now(), now(), v_customer_id,
        (COALESCE(v_source.connection_properties, '{}'::jsonb) - v_protected_keys) || v_replacements,
        v_source.supported_server_id,
        COALESCE(NULLIF(btrim(p_data->>'name'), ''), COALESCE(v_source.name, 'Connection') || ' Copy')
    );

    RETURN json_build_object(
        'id', v_new_connection_id::text,
        'project_id', v_project_id,
        'customer_server_id', v_new_connection_id,
        'connection_name', COALESCE(NULLIF(btrim(p_data->>'name'), ''), COALESCE(v_source.name, 'Connection') || ' Copy'),
        'supported_server_id', v_source.supported_server_id,
        'status', 'ACTIVE',
        'provenance', 'COPIED',
        'source_customer_server_id', v_source_id
    );
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;
COMMIT;
