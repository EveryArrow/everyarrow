\set ON_ERROR_STOP on
-- Issue #112: follows 20260912_foundry_surface_identity_issue_112.sql.
-- Requires the matching surface-aware artifact functions and handlers before deployment.
BEGIN;
LOCK TABLE event_manager.project_artifact, event_manager.project_endpoint IN ACCESS EXCLUSIVE MODE;
ALTER TABLE event_manager.project_artifact ADD COLUMN IF NOT EXISTS surface_id uuid;
ALTER TABLE event_manager.project_endpoint ADD COLUMN IF NOT EXISTS surface_id uuid;
-- Only canonical Foundry API artifact kinds are backfilled. Other project artifacts remain project-owned.
UPDATE event_manager.project_artifact artifact
SET surface_id = profile.surface_id
FROM event_manager.foundry_project_profile profile
WHERE artifact.project_id = profile.project_id AND profile.surface_id = profile.project_id
  AND artifact.surface_id IS NULL AND artifact.producer = 'foundry-plugin'
  AND artifact.artifact_type IN ('service_registry', 'postman_collection');
UPDATE event_manager.project_endpoint endpoint
SET surface_id = profile.surface_id
FROM event_manager.foundry_project_profile profile
WHERE endpoint.project_id = profile.project_id AND profile.surface_id = profile.project_id
  AND endpoint.surface_id IS NULL;
DO $$ BEGIN
IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='event_manager.project_artifact'::regclass AND conname='project_artifact_surface_fkey') THEN
ALTER TABLE event_manager.project_artifact ADD CONSTRAINT project_artifact_surface_fkey
  FOREIGN KEY(project_id,surface_id) REFERENCES event_manager.foundry_project_profile(project_id,surface_id) ON DELETE RESTRICT;
END IF;
IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='event_manager.project_endpoint'::regclass AND conname='project_endpoint_surface_fkey') THEN
ALTER TABLE event_manager.project_endpoint ADD CONSTRAINT project_endpoint_surface_fkey
  FOREIGN KEY(project_id,surface_id) REFERENCES event_manager.foundry_project_profile(project_id,surface_id) ON DELETE RESTRICT;
END IF;
END $$;
DROP INDEX IF EXISTS event_manager.event_manager_project_artifact_version_idx;
DROP INDEX IF EXISTS event_manager.event_manager_project_artifact_content_idx;
CREATE UNIQUE INDEX IF NOT EXISTS project_artifact_surface_version_idx
 ON event_manager.project_artifact(project_id,surface_id,artifact_type,version_number) WHERE surface_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS project_artifact_surface_content_idx
 ON event_manager.project_artifact(project_id,surface_id,artifact_type,content_sha256) WHERE surface_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS project_artifact_project_version_idx
 ON event_manager.project_artifact(project_id,artifact_type,version_number) WHERE surface_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS project_artifact_project_content_idx
 ON event_manager.project_artifact(project_id,artifact_type,content_sha256) WHERE surface_id IS NULL;
CREATE INDEX IF NOT EXISTS project_endpoint_surface_idx ON event_manager.project_endpoint(project_id,surface_id);
COMMIT;
