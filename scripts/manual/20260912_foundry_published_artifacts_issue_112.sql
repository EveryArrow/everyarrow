-- Run after the Foundry surface identity/artifact migrations.
-- Only ready legacy surfaces establish evidence of successful activation.
BEGIN;
WITH candidates AS (
    SELECT DISTINCT ON (artifact.project_id, artifact.surface_id, artifact.artifact_type)
           artifact.id
    FROM event_manager.project_artifact artifact
    JOIN event_manager.foundry_project_profile profile
      ON profile.project_id=artifact.project_id AND profile.surface_id=artifact.surface_id
    WHERE profile.generation_status='ready'
      AND artifact.artifact_type IN ('service_registry', 'postman_collection')
      AND artifact.lifecycle_state='GENERATED'
      AND NOT EXISTS (
          SELECT 1 FROM event_manager.project_artifact published
          WHERE published.project_id=artifact.project_id
            AND published.surface_id=artifact.surface_id
            AND published.artifact_type=artifact.artifact_type
            AND published.lifecycle_state='PUBLISHED'
      )
    ORDER BY artifact.project_id, artifact.surface_id, artifact.artifact_type, artifact.version_number DESC
)
UPDATE event_manager.project_artifact artifact
SET lifecycle_state='PUBLISHED', updated_at=now()
FROM candidates WHERE artifact.id=candidates.id;
COMMIT;
