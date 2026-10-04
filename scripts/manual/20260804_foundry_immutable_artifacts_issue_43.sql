\set ON_ERROR_STOP on

BEGIN;

ALTER TABLE event_manager.project_artifact
    ADD COLUMN IF NOT EXISTS version_number integer,
    ADD COLUMN IF NOT EXISTS content_sha256 text,
    ADD COLUMN IF NOT EXISTS lifecycle_state text,
    ADD COLUMN IF NOT EXISTS producer text,
    ADD COLUMN IF NOT EXISTS provenance text,
    ADD COLUMN IF NOT EXISTS metadata jsonb,
    ADD COLUMN IF NOT EXISTS storage_reference text;

DO $validate_project_ownership$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM event_manager.project_endpoint endpoint
        LEFT JOIN event_manager.project project_row ON project_row.id = endpoint.project_id
        WHERE endpoint.project_id IS NULL OR project_row.id IS NULL
    ) THEN
        RAISE EXCEPTION 'Cannot enforce Foundry endpoint ownership while orphan endpoints exist';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM event_manager.project_artifact artifact
        LEFT JOIN event_manager.project project_row ON project_row.id = artifact.project_id
        WHERE artifact.project_id IS NULL OR project_row.id IS NULL
    ) THEN
        RAISE EXCEPTION 'Cannot enforce Foundry artifact ownership while orphan artifacts exist';
    END IF;
END
$validate_project_ownership$;

UPDATE event_manager.project_artifact
SET artifact_type = COALESCE(NULLIF(artifact_type, ''), 'legacy'),
    version_number = COALESCE(version_number, 1),
    content = CASE
        WHEN content IS NULL AND storage_reference IS NULL THEN 'null'::jsonb
        ELSE content
    END,
    lifecycle_state = COALESCE(NULLIF(lifecycle_state, ''), 'GENERATED'),
    producer = COALESCE(NULLIF(producer, ''), 'legacy-foundry'),
    provenance = COALESCE(NULLIF(provenance, ''), 'MIGRATED'),
    metadata = COALESCE(metadata, '{}'::jsonb),
    created_at = COALESCE(created_at, now()),
    updated_at = COALESCE(updated_at, created_at, now());

UPDATE event_manager.project_artifact
SET content_sha256 = encode(
        sha256(convert_to(COALESCE(content, to_jsonb(storage_reference))::text, 'UTF8')),
        'hex'
    )
WHERE content_sha256 IS NULL OR content_sha256 !~ '^[0-9a-f]{64}$';

DROP INDEX IF EXISTS event_manager.event_manager_project_artifact_type_idx;

ALTER TABLE event_manager.project_endpoint
    ALTER COLUMN project_id SET NOT NULL;

ALTER TABLE event_manager.project_artifact
    ALTER COLUMN project_id SET NOT NULL,
    ALTER COLUMN artifact_type SET NOT NULL,
    ALTER COLUMN version_number SET NOT NULL,
    ALTER COLUMN content_sha256 SET NOT NULL,
    ALTER COLUMN lifecycle_state SET DEFAULT 'GENERATED',
    ALTER COLUMN lifecycle_state SET NOT NULL,
    ALTER COLUMN producer SET DEFAULT 'foundry-plugin',
    ALTER COLUMN producer SET NOT NULL,
    ALTER COLUMN provenance SET DEFAULT 'GENERATED',
    ALTER COLUMN provenance SET NOT NULL,
    ALTER COLUMN metadata SET DEFAULT '{}'::jsonb,
    ALTER COLUMN metadata SET NOT NULL,
    ALTER COLUMN created_at SET DEFAULT now(),
    ALTER COLUMN created_at SET NOT NULL,
    ALTER COLUMN updated_at SET DEFAULT now(),
    ALTER COLUMN updated_at SET NOT NULL;

DO $constraints$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_endpoint_project_id_fkey'
          AND conrelid = 'event_manager.project_endpoint'::regclass
    ) THEN
        ALTER TABLE event_manager.project_endpoint
            ADD CONSTRAINT project_endpoint_project_id_fkey
            FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_artifact_project_id_fkey'
          AND conrelid = 'event_manager.project_artifact'::regclass
    ) THEN
        ALTER TABLE event_manager.project_artifact
            ADD CONSTRAINT project_artifact_project_id_fkey
            FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_artifact_version_number_check'
          AND conrelid = 'event_manager.project_artifact'::regclass
    ) THEN
        ALTER TABLE event_manager.project_artifact
            ADD CONSTRAINT project_artifact_version_number_check CHECK (version_number > 0);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_artifact_content_sha256_check'
          AND conrelid = 'event_manager.project_artifact'::regclass
    ) THEN
        ALTER TABLE event_manager.project_artifact
            ADD CONSTRAINT project_artifact_content_sha256_check
            CHECK (content_sha256 ~ '^[0-9a-f]{64}$');
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_artifact_lifecycle_state_check'
          AND conrelid = 'event_manager.project_artifact'::regclass
    ) THEN
        ALTER TABLE event_manager.project_artifact
            ADD CONSTRAINT project_artifact_lifecycle_state_check
            CHECK (lifecycle_state IN ('GENERATED', 'PUBLISHED', 'RETIRED', 'FAILED'));
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_artifact_content_location_check'
          AND conrelid = 'event_manager.project_artifact'::regclass
    ) THEN
        ALTER TABLE event_manager.project_artifact
            ADD CONSTRAINT project_artifact_content_location_check
            CHECK (content IS NOT NULL OR storage_reference IS NOT NULL);
    END IF;
END
$constraints$;

CREATE UNIQUE INDEX IF NOT EXISTS event_manager_project_artifact_version_idx
    ON event_manager.project_artifact (project_id, artifact_type, version_number);
CREATE UNIQUE INDEX IF NOT EXISTS event_manager_project_artifact_content_idx
    ON event_manager.project_artifact (project_id, artifact_type, content_sha256);
CREATE INDEX IF NOT EXISTS event_manager_project_artifact_list_idx
    ON event_manager.project_artifact (project_id, artifact_type, version_number DESC);

\ir 20260804_foundry_immutable_artifacts_issue_43_functions.sql

COMMIT;
