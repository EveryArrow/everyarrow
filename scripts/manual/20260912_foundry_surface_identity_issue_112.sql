\set ON_ERROR_STOP on
-- FoundryRefactor issue #112. Apply only with the matching surface-aware handlers.
-- This changes metadata ownership, never client database tables.
BEGIN;
LOCK TABLE event_manager.foundry_project_profile IN ACCESS EXCLUSIVE MODE;
ALTER TABLE event_manager.foundry_project_profile
    ADD COLUMN IF NOT EXISTS surface_id uuid,
    ADD COLUMN IF NOT EXISTS name text;
-- Preserve legacy identity so existing endpoint links can be migrated without guessing.
UPDATE event_manager.foundry_project_profile AS profile
SET surface_id = profile.project_id
WHERE profile.surface_id IS NULL;
UPDATE event_manager.foundry_project_profile AS profile
SET name = project.name
FROM event_manager.project AS project
WHERE project.id = profile.project_id AND profile.name IS NULL;
ALTER TABLE event_manager.foundry_project_profile
    ALTER COLUMN surface_id SET DEFAULT gen_random_uuid(),
    ALTER COLUMN surface_id SET NOT NULL,
    ALTER COLUMN name SET NOT NULL;
ALTER TABLE event_manager.foundry_project_profile
    DROP CONSTRAINT IF EXISTS foundry_project_profile_pkey;
ALTER TABLE event_manager.foundry_project_profile
    ADD CONSTRAINT foundry_project_profile_pkey PRIMARY KEY (surface_id);
CREATE UNIQUE INDEX IF NOT EXISTS foundry_surface_project_identity_idx
    ON event_manager.foundry_project_profile(project_id, surface_id);
COMMIT;
