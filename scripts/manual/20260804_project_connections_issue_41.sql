\set ON_ERROR_STOP on

BEGIN;

CREATE TABLE IF NOT EXISTS event_manager.project_connection (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    project_id uuid NOT NULL,
    customer_server_id integer NOT NULL,
    status text DEFAULT 'ACTIVE'::text NOT NULL,
    provenance text DEFAULT 'REUSED'::text NOT NULL,
    source_customer_server_id integer,
    associated_by_principal_id uuid,
    dissociated_by_principal_id uuid,
    created_at timestamptz DEFAULT now() NOT NULL,
    updated_at timestamptz DEFAULT now() NOT NULL,
    dissociated_at timestamptz,
    CONSTRAINT project_connection_pkey PRIMARY KEY (id),
    CONSTRAINT project_connection_status_check CHECK (status IN ('ACTIVE', 'REMOVED')),
    CONSTRAINT project_connection_provenance_check CHECK (provenance IN ('REUSED', 'COPIED'))
);

DO $constraints$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_connection_project_id_fkey'
          AND conrelid = 'event_manager.project_connection'::regclass
    ) THEN
        ALTER TABLE event_manager.project_connection
            ADD CONSTRAINT project_connection_project_id_fkey
            FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_connection_customer_server_id_fkey'
          AND conrelid = 'event_manager.project_connection'::regclass
    ) THEN
        ALTER TABLE event_manager.project_connection
            ADD CONSTRAINT project_connection_customer_server_id_fkey
            FOREIGN KEY (customer_server_id) REFERENCES connector.customer_server(id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_connection_source_customer_server_id_fkey'
          AND conrelid = 'event_manager.project_connection'::regclass
    ) THEN
        ALTER TABLE event_manager.project_connection
            ADD CONSTRAINT project_connection_source_customer_server_id_fkey
            FOREIGN KEY (source_customer_server_id) REFERENCES connector.customer_server(id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_connection_associated_by_principal_id_fkey'
          AND conrelid = 'event_manager.project_connection'::regclass
    ) THEN
        ALTER TABLE event_manager.project_connection
            ADD CONSTRAINT project_connection_associated_by_principal_id_fkey
            FOREIGN KEY (associated_by_principal_id) REFERENCES app_security.principal(id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_connection_dissociated_by_principal_id_fkey'
          AND conrelid = 'event_manager.project_connection'::regclass
    ) THEN
        ALTER TABLE event_manager.project_connection
            ADD CONSTRAINT project_connection_dissociated_by_principal_id_fkey
            FOREIGN KEY (dissociated_by_principal_id) REFERENCES app_security.principal(id) ON DELETE RESTRICT;
    END IF;
END
$constraints$;

CREATE INDEX IF NOT EXISTS project_connection_project_status_updated_idx
    ON event_manager.project_connection (project_id, status, updated_at DESC);
CREATE INDEX IF NOT EXISTS project_connection_server_status_idx
    ON event_manager.project_connection (customer_server_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS project_connection_active_unique_idx
    ON event_manager.project_connection (project_id, customer_server_id)
    WHERE status = 'ACTIVE';

-- Existing Foundry projects already selected a customer connection. Materialize
-- that relationship without changing either identity or copying protected data.
INSERT INTO event_manager.project_connection (
    project_id, customer_server_id, status, provenance, created_at, updated_at
)
SELECT p.id, fp.customer_server_id, 'ACTIVE', 'REUSED',
       LEAST(p.created_at, fp.created_at), GREATEST(p.updated_at, fp.updated_at)
FROM event_manager.project p
JOIN event_manager.foundry_project_profile fp ON fp.project_id = p.id
JOIN connector.customer_server cs
  ON cs.id = fp.customer_server_id
 AND cs.customer_id = p.customer_id
WHERE NOT EXISTS (
    SELECT 1
    FROM event_manager.project_connection existing
    WHERE existing.project_id = p.id
      AND existing.customer_server_id = fp.customer_server_id
      AND existing.status = 'ACTIVE'
);

CREATE OR REPLACE FUNCTION event_manager.project_connection_select_by_project_id(p_data json)
RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'event_manager', 'connector', 'public'
AS $function$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_include_removed boolean := COALESCE(NULLIF(p_data->>'include_removed', '')::boolean, false);
    v_result json;
BEGIN
    IF v_project_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id and customer_id are required');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project p
        WHERE p.id = v_project_id AND p.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Project not found');
    END IF;

    SELECT COALESCE(json_agg(json_build_object(
        'id', pc.id,
        'project_id', pc.project_id,
        'customer_server_id', pc.customer_server_id,
        'connection_name', cs.name,
        'supported_server_id', cs.supported_server_id,
        'server_name', ss.name,
        'server_type', ss.type,
        'status', pc.status,
        'provenance', pc.provenance,
        'source_customer_server_id', pc.source_customer_server_id,
        'created_at', pc.created_at,
        'updated_at', pc.updated_at,
        'dissociated_at', pc.dissociated_at
    ) ORDER BY pc.updated_at DESC), '[]'::json)
    INTO v_result
    FROM event_manager.project_connection pc
    JOIN event_manager.project p ON p.id = pc.project_id
    JOIN connector.customer_server cs ON cs.id = pc.customer_server_id
    JOIN connector.supported_servers ss ON ss.id = cs.supported_server_id
    WHERE pc.project_id = v_project_id
      AND p.customer_id = v_customer_id
      AND cs.customer_id = v_customer_id
      AND (v_include_removed OR pc.status = 'ACTIVE');
    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION event_manager.project_connection_associate(p_data json)
RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'event_manager', 'connector', 'public'
AS $function$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_server_id integer := NULLIF(p_data->>'customer_server_id', '')::integer;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := COALESCE(
        NULLIF(p_data#>>'{_security,principal_id}', '')::uuid,
        NULLIF(p_data->>'principal_id', '')::uuid,
        NULLIF(p_data->>'associated_by_principal_id', '')::uuid
    );
    v_association event_manager.project_connection%ROWTYPE;
BEGIN
    IF v_project_id IS NULL OR v_customer_server_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id, customer_server_id, and customer_id are required');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project p
        WHERE p.id = v_project_id AND p.customer_id = v_customer_id AND p.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project not found');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM connector.customer_server cs
        WHERE cs.id = v_customer_server_id AND cs.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Connection not found');
    END IF;

    LOCK TABLE event_manager.project_connection IN SHARE ROW EXCLUSIVE MODE;
    SELECT pc.* INTO v_association
    FROM event_manager.project_connection pc
    WHERE pc.project_id = v_project_id AND pc.customer_server_id = v_customer_server_id
    ORDER BY pc.created_at DESC
    LIMIT 1 FOR UPDATE;

    IF v_association.id IS NULL THEN
        INSERT INTO event_manager.project_connection (
            project_id, customer_server_id, status, provenance,
            associated_by_principal_id, created_at, updated_at
        ) VALUES (
            v_project_id, v_customer_server_id, 'ACTIVE', 'REUSED',
            v_actor_id, now(), now()
        ) RETURNING * INTO v_association;
    ELSIF v_association.status <> 'ACTIVE' THEN
        UPDATE event_manager.project_connection pc
        SET status = 'ACTIVE', provenance = 'REUSED', source_customer_server_id = NULL,
            associated_by_principal_id = v_actor_id, dissociated_by_principal_id = NULL,
            dissociated_at = NULL, updated_at = now()
        WHERE pc.id = v_association.id
        RETURNING * INTO v_association;
    END IF;

    RETURN json_build_object(
        'id', v_association.id,
        'project_id', v_association.project_id,
        'customer_server_id', v_association.customer_server_id,
        'status', v_association.status,
        'provenance', v_association.provenance,
        'created_at', v_association.created_at,
        'updated_at', v_association.updated_at
    );
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION event_manager.project_connection_dissociate(p_data json)
RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'event_manager', 'public'
AS $function$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := COALESCE(
        NULLIF(p_data#>>'{_security,principal_id}', '')::uuid,
        NULLIF(p_data->>'principal_id', '')::uuid,
        NULLIF(p_data->>'dissociated_by_principal_id', '')::uuid
    );
    v_association event_manager.project_connection%ROWTYPE;
BEGIN
    IF v_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'id and customer_id are required');
    END IF;
    UPDATE event_manager.project_connection pc
    SET status = 'REMOVED',
        dissociated_by_principal_id = COALESCE(pc.dissociated_by_principal_id, v_actor_id),
        dissociated_at = COALESCE(pc.dissociated_at, now()),
        updated_at = now()
    FROM event_manager.project p
    WHERE pc.id = v_id
      AND p.id = pc.project_id
      AND p.customer_id = v_customer_id
      AND pc.status = 'ACTIVE'
    RETURNING pc.* INTO v_association;
    IF v_association.id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project connection not found');
    END IF;
    RETURN json_build_object(
        'id', v_association.id,
        'project_id', v_association.project_id,
        'customer_server_id', v_association.customer_server_id,
        'status', v_association.status,
        'dissociated_at', v_association.dissociated_at
    );
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION event_manager.project_connection_copy(p_data json)
RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'event_manager', 'connector', 'public'
AS $function$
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
    v_association_id uuid;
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
        WHERE p.id = v_project_id AND p.customer_id = v_customer_id AND p.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project not found');
    END IF;

    SELECT cs.* INTO v_source
    FROM connector.customer_server cs
    WHERE cs.id = v_source_id AND cs.customer_id = v_customer_id;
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
    INSERT INTO event_manager.project_connection (
        project_id, customer_server_id, status, provenance,
        source_customer_server_id, associated_by_principal_id, created_at, updated_at
    ) VALUES (
        v_project_id, v_new_connection_id, 'ACTIVE', 'COPIED',
        v_source_id, v_actor_id, now(), now()
    ) RETURNING id INTO v_association_id;
    RETURN json_build_object(
        'id', v_association_id,
        'project_id', v_project_id,
        'customer_server_id', v_new_connection_id,
        'connection_name', COALESCE(NULLIF(btrim(p_data->>'name'), ''), COALESCE(v_source.name, 'Connection') || ' Copy'),
        'supported_server_id', v_source.supported_server_id,
        'status', 'ACTIVE',
        'provenance', 'COPIED',
        'source_customer_server_id', v_source_id
    );
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

COMMIT;
