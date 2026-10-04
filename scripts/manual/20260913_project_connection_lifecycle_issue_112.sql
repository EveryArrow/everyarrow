\set ON_ERROR_STOP on
-- Keep archived project history after a connection is removed; active references must remain valid.
BEGIN;
ALTER TABLE event_manager.foundry_project_profile
    ALTER COLUMN customer_server_id DROP NOT NULL,
    DROP CONSTRAINT IF EXISTS foundry_project_profile_customer_server_id_fkey;
ALTER TABLE event_manager.foundry_project_profile
    ADD CONSTRAINT foundry_project_profile_customer_server_id_fkey
    FOREIGN KEY (customer_server_id) REFERENCES connector.customer_server(id) ON DELETE SET NULL;
ALTER TABLE event_manager.project_connection
    ALTER COLUMN customer_server_id DROP NOT NULL,
    DROP CONSTRAINT IF EXISTS project_connection_customer_server_id_fkey,
    DROP CONSTRAINT IF EXISTS project_connection_source_customer_server_id_fkey;
ALTER TABLE event_manager.project_connection
    ADD CONSTRAINT project_connection_customer_server_id_fkey
        FOREIGN KEY (customer_server_id) REFERENCES connector.customer_server(id) ON DELETE SET NULL,
    ADD CONSTRAINT project_connection_source_customer_server_id_fkey
        FOREIGN KEY (source_customer_server_id) REFERENCES connector.customer_server(id) ON DELETE SET NULL;

CREATE OR REPLACE FUNCTION event_manager.guard_project_connection_removal() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, event_manager, pg_temp AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF NEW.project_id IS NOT DISTINCT FROM OLD.project_id
           AND NEW.customer_server_id IS NOT DISTINCT FROM OLD.customer_server_id
           AND (NEW.status IS NOT DISTINCT FROM OLD.status OR NEW.status='ACTIVE') THEN
            RETURN NEW;
        END IF;
    END IF;
    PERFORM 1 FROM event_manager.project WHERE id=OLD.project_id AND status='ACTIVE' FOR SHARE;
    IF FOUND THEN
        RAISE EXCEPTION USING ERRCODE='23503', MESSAGE='Archive the project before removing its connection reference.';
    END IF;
    UPDATE event_manager.foundry_project_profile SET customer_server_id=NULL
    WHERE project_id=OLD.project_id AND customer_server_id=OLD.customer_server_id;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS guard_project_connection_removal ON event_manager.project_connection;
CREATE TRIGGER guard_project_connection_removal
BEFORE DELETE OR UPDATE OF project_id,customer_server_id,status ON event_manager.project_connection
FOR EACH ROW EXECUTE FUNCTION event_manager.guard_project_connection_removal();

CREATE OR REPLACE FUNCTION event_manager.guard_saved_connection_removal() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, event_manager, pg_temp AS $$
BEGIN
    PERFORM 1 FROM event_manager.project p WHERE p.status='ACTIVE' AND (
        EXISTS (SELECT 1 FROM event_manager.project_connection pc WHERE pc.project_id=p.id
                AND (pc.customer_server_id=OLD.id OR pc.source_customer_server_id=OLD.id))
        OR EXISTS (SELECT 1 FROM event_manager.foundry_project_profile fp
                   WHERE fp.project_id=p.id AND fp.customer_server_id=OLD.id)) FOR SHARE;
    IF FOUND THEN
        RAISE EXCEPTION USING ERRCODE='23503', MESSAGE='Archive all referencing projects before deleting this connection.';
    END IF;
    RETURN OLD;
END;
$$;
DROP TRIGGER IF EXISTS guard_saved_connection_removal ON connector.customer_server;
CREATE TRIGGER guard_saved_connection_removal BEFORE DELETE ON connector.customer_server
FOR EACH ROW EXECUTE FUNCTION event_manager.guard_saved_connection_removal();

CREATE OR REPLACE FUNCTION event_manager.guard_project_connection_restore() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, event_manager, pg_temp AS $$
BEGIN
    IF NEW.status='ACTIVE' AND OLD.status IS DISTINCT FROM NEW.status AND (
        EXISTS (SELECT 1 FROM event_manager.foundry_project_profile fp
                WHERE fp.project_id=NEW.id AND fp.customer_server_id IS NULL)
        OR EXISTS (SELECT 1 FROM event_manager.project_connection pc
                   WHERE pc.project_id=NEW.id AND pc.status='ACTIVE' AND pc.customer_server_id IS NULL)) THEN
        RAISE EXCEPTION USING ERRCODE='23503', MESSAGE='Replace missing project connections before restoring the project.';
    END IF;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS guard_project_connection_restore ON event_manager.project;
CREATE TRIGGER guard_project_connection_restore BEFORE UPDATE OF status ON event_manager.project
FOR EACH ROW EXECUTE FUNCTION event_manager.guard_project_connection_restore();
COMMIT;
