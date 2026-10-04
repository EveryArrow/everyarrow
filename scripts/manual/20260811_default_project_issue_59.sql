BEGIN;

ALTER TABLE event_manager.project
    ADD COLUMN IF NOT EXISTS is_default boolean NOT NULL DEFAULT false;

CREATE UNIQUE INDEX IF NOT EXISTS project_one_default_per_customer_idx
    ON event_manager.project (customer_id)
    WHERE is_default;

CREATE OR REPLACE FUNCTION event_manager.project_protect_default()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.is_default AND TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'The default project cannot be deleted.';
    END IF;

    IF OLD.is_default AND (
        NOT NEW.is_default
        OR NEW.status <> 'ACTIVE'
        OR NEW.archived_at IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'The default project must remain active and cannot be archived.';
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS project_protect_default_trigger
    ON event_manager.project;
CREATE TRIGGER project_protect_default_trigger
    BEFORE UPDATE OR DELETE ON event_manager.project
    FOR EACH ROW
    EXECUTE FUNCTION event_manager.project_protect_default();

CREATE OR REPLACE FUNCTION event_manager.project_resolve_default(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_project event_manager.project%ROWTYPE;
BEGIN
    IF json_typeof(p_data) <> 'object' THEN
        RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
    END IF;
    IF v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;

    -- Serialize bootstrap per customer without locking unrelated customers.
    PERFORM pg_advisory_xact_lock(hashtextextended(v_customer_id::text, 59));

    SELECT p.*
    INTO v_project
    FROM event_manager.project p
    WHERE p.customer_id = v_customer_id
      AND p.is_default
    LIMIT 1;

    IF v_project.id IS NULL THEN
        INSERT INTO event_manager.project (
            customer_id,
            name,
            description,
            status,
            is_default,
            created_at,
            updated_at
        ) VALUES (
            v_customer_id,
            'Default Project',
            'Default EveryArrow workspace.',
            'ACTIVE',
            true,
            now(),
            now()
        )
        RETURNING * INTO v_project;
    END IF;

    RETURN row_to_json(v_project);
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;

COMMENT ON FUNCTION event_manager.project_resolve_default(json) IS
    'Idempotently resolves the single active default project for an authenticated customer.';

CREATE OR REPLACE FUNCTION event_manager.project_archive(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'event_manager', 'public'
AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := NULLIF(p_data->>'principal_id', '')::uuid;
    v_result json;
BEGIN
    IF EXISTS (
        SELECT 1
        FROM event_manager.project p
        WHERE p.id = v_id
          AND p.customer_id = v_customer_id
          AND p.is_default
    ) THEN
        RETURN json_build_object(
            'status', 'error',
            'message', 'The default project cannot be archived.'
        );
    END IF;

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

COMMENT ON FUNCTION event_manager.project_archive(json) IS
    'Archives a customer-scoped non-default project without deleting dependent resources.';

COMMIT;
