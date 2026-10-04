BEGIN;
ALTER TABLE event_manager.foundry_project_profile
    ADD COLUMN IF NOT EXISTS description text NOT NULL DEFAULT '';
COMMIT;
