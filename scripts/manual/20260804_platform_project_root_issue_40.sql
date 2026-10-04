\set ON_ERROR_STOP on

BEGIN;

LOCK TABLE event_manager.project IN SHARE ROW EXCLUSIVE MODE;

ALTER TABLE event_manager.project
    ADD COLUMN IF NOT EXISTS description text,
    ADD COLUMN IF NOT EXISTS archived_at timestamptz,
    ADD COLUMN IF NOT EXISTS archived_by_principal_id uuid;

CREATE TABLE IF NOT EXISTS event_manager.foundry_project_profile (
    project_id uuid PRIMARY KEY,
    customer_server_id integer NOT NULL,
    schema_name text,
    selected_tables jsonb NOT NULL DEFAULT '[]'::jsonb,
    table_functions jsonb NOT NULL DEFAULT '{}'::jsonb,
    generation_status text NOT NULL DEFAULT 'created',
    generation_status_detail text,
    model_id uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- Existing project rows are Foundry projects. Copy their Foundry projection
-- before removing product-specific columns from the platform root. Dynamic SQL
-- keeps the migration safe to rerun after those legacy columns are gone.
DO $migration$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'event_manager'
          AND table_name = 'project'
          AND column_name = 'customer_server_id'
    ) THEN
        EXECUTE $sql$
            INSERT INTO event_manager.foundry_project_profile (
                project_id, customer_server_id, schema_name, selected_tables,
                table_functions, generation_status, generation_status_detail,
                model_id, created_at, updated_at
            )
            SELECT project_row.id,
                   project_row.customer_server_id,
                   project_row.schema_name,
                   COALESCE(project_row.selected_tables, '[]'::jsonb),
                   COALESCE(project_row.table_functions, '{}'::jsonb),
                   COALESCE(project_row.status, 'created'),
                   project_row.status_detail,
                   project_row.model_id,
                   COALESCE(project_row.created_at, now()),
                   COALESCE(project_row.updated_at, now())
            FROM event_manager.project AS project_row
            WHERE project_row.customer_server_id IS NOT NULL
            ON CONFLICT (project_id) DO UPDATE
            SET customer_server_id = EXCLUDED.customer_server_id,
                schema_name = EXCLUDED.schema_name,
                selected_tables = EXCLUDED.selected_tables,
                table_functions = EXCLUDED.table_functions,
                generation_status = EXCLUDED.generation_status,
                generation_status_detail = EXCLUDED.generation_status_detail,
                model_id = EXCLUDED.model_id,
                updated_at = EXCLUDED.updated_at
        $sql$;
    END IF;
END
$migration$;

UPDATE event_manager.project
SET name = COALESCE(NULLIF(btrim(name), ''), 'Untitled Project'),
    status = CASE
        WHEN status IN ('ACTIVE', 'ARCHIVED') THEN status
        ELSE 'ACTIVE'
    END,
    created_at = COALESCE(created_at, now()),
    updated_at = COALESCE(updated_at, now());

DO $validation$
BEGIN
    IF EXISTS (SELECT 1 FROM event_manager.project WHERE customer_id IS NULL) THEN
        RAISE EXCEPTION 'Cannot normalize projects with no customer_id';
    END IF;
END
$validation$;

ALTER TABLE event_manager.project
    ALTER COLUMN customer_id SET NOT NULL,
    ALTER COLUMN name SET NOT NULL,
    ALTER COLUMN status SET DEFAULT 'ACTIVE',
    ALTER COLUMN status SET NOT NULL,
    ALTER COLUMN created_at SET DEFAULT now(),
    ALTER COLUMN created_at SET NOT NULL,
    ALTER COLUMN updated_at SET DEFAULT now(),
    ALTER COLUMN updated_at SET NOT NULL;

ALTER TABLE event_manager.project DROP CONSTRAINT IF EXISTS project_model_id_fkey;
ALTER TABLE event_manager.project DROP CONSTRAINT IF EXISTS project_status_check;
ALTER TABLE event_manager.project
    ADD CONSTRAINT project_status_check CHECK (status IN ('ACTIVE', 'ARCHIVED'));

ALTER TABLE event_manager.project
    DROP COLUMN IF EXISTS customer_server_id,
    DROP COLUMN IF EXISTS schema_name,
    DROP COLUMN IF EXISTS selected_tables,
    DROP COLUMN IF EXISTS table_functions,
    DROP COLUMN IF EXISTS status_detail,
    DROP COLUMN IF EXISTS model_id;

DO $constraints$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_customer_id_fkey'
          AND conrelid = 'event_manager.project'::regclass
    ) THEN
        ALTER TABLE event_manager.project
            ADD CONSTRAINT project_customer_id_fkey
            FOREIGN KEY (customer_id) REFERENCES app_security.customer(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_archived_by_principal_id_fkey'
          AND conrelid = 'event_manager.project'::regclass
    ) THEN
        ALTER TABLE event_manager.project
            ADD CONSTRAINT project_archived_by_principal_id_fkey
            FOREIGN KEY (archived_by_principal_id) REFERENCES app_security.principal(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'foundry_project_profile_project_id_fkey'
          AND conrelid = 'event_manager.foundry_project_profile'::regclass
    ) THEN
        ALTER TABLE event_manager.foundry_project_profile
            ADD CONSTRAINT foundry_project_profile_project_id_fkey
            FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'foundry_project_profile_customer_server_id_fkey'
          AND conrelid = 'event_manager.foundry_project_profile'::regclass
    ) THEN
        ALTER TABLE event_manager.foundry_project_profile
            ADD CONSTRAINT foundry_project_profile_customer_server_id_fkey
            FOREIGN KEY (customer_server_id) REFERENCES connector.customer_server(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'foundry_project_profile_model_id_fkey'
          AND conrelid = 'event_manager.foundry_project_profile'::regclass
    ) THEN
        ALTER TABLE event_manager.foundry_project_profile
            ADD CONSTRAINT foundry_project_profile_model_id_fkey
            FOREIGN KEY (model_id) REFERENCES event_manager.model(id) ON DELETE RESTRICT;
    END IF;
END
$constraints$;

CREATE INDEX IF NOT EXISTS project_customer_status_updated_idx
    ON event_manager.project (customer_id, status, updated_at DESC);

CREATE OR REPLACE FUNCTION event_manager.project_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_name text := NULLIF(btrim(p_data->>'name'), '');
    v_result json;
BEGIN
    IF json_typeof(p_data) <> 'object' THEN
        RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
    END IF;
    IF v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;
    IF v_name IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Project name is required');
    END IF;

    INSERT INTO event_manager.project (
        id, customer_id, name, description, status, created_at, updated_at
    ) VALUES (
        v_id, v_customer_id, v_name, NULLIF(btrim(p_data->>'description'), ''),
        'ACTIVE', now(), now()
    )
    RETURNING row_to_json(project) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.project_select_by_customer_id(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_include_archived boolean := COALESCE(NULLIF(p_data->>'include_archived', '')::boolean, false);
    v_result json;
BEGIN
    IF v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;

    SELECT COALESCE(json_agg(row_to_json(project_row) ORDER BY project_row.updated_at DESC), '[]'::json)
    INTO v_result
    FROM event_manager.project AS project_row
    WHERE project_row.customer_id = v_customer_id
      AND (v_include_archived OR project_row.status = 'ACTIVE');

    RETURN v_result;
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.project_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    SELECT row_to_json(project_row)
    INTO v_result
    FROM event_manager.project AS project_row
    WHERE project_row.id = v_id
      AND project_row.customer_id = v_customer_id;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Project not found'));
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.project_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    UPDATE event_manager.project AS project_row
    SET name = CASE
            WHEN p_data::jsonb ? 'name' THEN COALESCE(NULLIF(btrim(p_data->>'name'), ''), project_row.name)
            ELSE project_row.name
        END,
        description = CASE
            WHEN p_data::jsonb ? 'description' THEN NULLIF(btrim(p_data->>'description'), '')
            ELSE project_row.description
        END,
        updated_at = now()
    WHERE project_row.id = v_id
      AND project_row.customer_id = v_customer_id
      AND project_row.status = 'ACTIVE'
    RETURNING row_to_json(project_row) INTO v_result;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Active project not found'));
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.project_archive(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := NULLIF(p_data->>'principal_id', '')::uuid;
    v_result json;
BEGIN
    UPDATE event_manager.project AS project_row
    SET status = 'ARCHIVED',
        archived_at = COALESCE(project_row.archived_at, now()),
        archived_by_principal_id = COALESCE(project_row.archived_by_principal_id, v_actor_id),
        updated_at = now()
    WHERE project_row.id = v_id
      AND project_row.customer_id = v_customer_id
    RETURNING row_to_json(project_row) INTO v_result;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Project not found'));
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;

-- Backward-compatible database contract: legacy callers asking to delete a
-- project now receive the same safe archive transition.
CREATE OR REPLACE FUNCTION event_manager.project_delete(p_data json) RETURNS json
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
AS $$
    SELECT event_manager.project_archive(p_data);
$$;

COMMIT;
