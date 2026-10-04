\set ON_ERROR_STOP on

BEGIN;

ALTER TABLE pipeline.pipeline_metadata
    ADD COLUMN IF NOT EXISTS project_id uuid;
ALTER TABLE pipeline.pipeline_metadata_group
    ADD COLUMN IF NOT EXISTS project_id uuid;
ALTER TABLE pipeline.pipeline_metadata_group_mapping
    ADD COLUMN IF NOT EXISTS project_id uuid;

DO $validate$
BEGIN
    IF EXISTS (SELECT 1 FROM pipeline.pipeline_metadata WHERE customer_id IS NULL) THEN
        RAISE EXCEPTION 'Cannot backfill pipeline_metadata rows without customer_id';
    END IF;
    IF EXISTS (SELECT 1 FROM pipeline.pipeline_metadata_group WHERE customer_id IS NULL) THEN
        RAISE EXCEPTION 'Cannot backfill pipeline_metadata_group rows without customer_id';
    END IF;
    IF EXISTS (
        SELECT 1
        FROM pipeline.pipeline_metadata_group_mapping mapping
        JOIN pipeline.pipeline_metadata_group g ON g.id = mapping.group_id
        JOIN pipeline.pipeline_metadata pm ON pm.id = mapping.id
        WHERE g.customer_id IS DISTINCT FROM pm.customer_id
    ) THEN
        RAISE EXCEPTION 'Existing orchestration mapping crosses customer ownership';
    END IF;
END
$validate$;

WITH customers AS (
    SELECT customer_id FROM pipeline.pipeline_metadata
    UNION
    SELECT customer_id FROM pipeline.pipeline_metadata_group
), legacy_projects AS (
    SELECT customer_id,
           md5(customer_id::text || ':everyarrow:legacy-dittoe')::uuid AS project_id
    FROM customers
    WHERE customer_id IS NOT NULL
)
INSERT INTO event_manager.project (
    id, customer_id, name, description, status, created_at, updated_at
)
SELECT project_id, customer_id, 'Legacy DITTOE',
       'Deterministic migration owner for pre-project DITTOE records',
       'ACTIVE', now(), now()
FROM legacy_projects
ON CONFLICT (id) DO NOTHING;

UPDATE pipeline.pipeline_metadata metadata_row
SET project_id = md5(metadata_row.customer_id::text || ':everyarrow:legacy-dittoe')::uuid
WHERE metadata_row.project_id IS NULL;

UPDATE pipeline.pipeline_metadata_group group_row
SET project_id = md5(group_row.customer_id::text || ':everyarrow:legacy-dittoe')::uuid
WHERE group_row.project_id IS NULL;

UPDATE pipeline.pipeline_metadata_group_mapping mapping
SET project_id = group_row.project_id
FROM pipeline.pipeline_metadata_group group_row,
     pipeline.pipeline_metadata metadata_row
WHERE mapping.group_id = group_row.id
  AND mapping.id = metadata_row.id
  AND group_row.project_id = metadata_row.project_id
  AND mapping.project_id IS NULL;

DO $validate_mapping$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM pipeline.pipeline_metadata_group_mapping mapping
        LEFT JOIN pipeline.pipeline_metadata_group g ON g.id = mapping.group_id
        LEFT JOIN pipeline.pipeline_metadata pm ON pm.id = mapping.id
        WHERE mapping.project_id IS NULL
           OR g.project_id IS DISTINCT FROM pm.project_id
           OR mapping.project_id IS DISTINCT FROM g.project_id
    ) THEN
        RAISE EXCEPTION 'Cannot backfill a mapping whose orchestration and pipeline have different projects';
    END IF;
END
$validate_mapping$;

ALTER TABLE pipeline.pipeline_metadata
    ALTER COLUMN customer_id SET NOT NULL,
    ALTER COLUMN project_id SET NOT NULL;
ALTER TABLE pipeline.pipeline_metadata_group
    ALTER COLUMN customer_id SET NOT NULL,
    ALTER COLUMN project_id SET NOT NULL;
ALTER TABLE pipeline.pipeline_metadata_group_mapping
    ALTER COLUMN project_id SET NOT NULL;

DO $constraints$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'project_id_customer_id_key'
          AND conrelid = 'event_manager.project'::regclass
    ) THEN
        ALTER TABLE event_manager.project
            ADD CONSTRAINT project_id_customer_id_key UNIQUE (id, customer_id);
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'pipeline_metadata_id_project_id_key'
          AND conrelid = 'pipeline.pipeline_metadata'::regclass
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata
            ADD CONSTRAINT pipeline_metadata_id_project_id_key UNIQUE (id, project_id);
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'pipeline_metadata_group_id_project_id_key'
          AND conrelid = 'pipeline.pipeline_metadata_group'::regclass
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata_group
            ADD CONSTRAINT pipeline_metadata_group_id_project_id_key UNIQUE (id, project_id);
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'pipeline_metadata_project_customer_fkey'
          AND conrelid = 'pipeline.pipeline_metadata'::regclass
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata
            ADD CONSTRAINT pipeline_metadata_project_customer_fkey
            FOREIGN KEY (project_id, customer_id)
            REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'pipeline_metadata_group_project_customer_fkey'
          AND conrelid = 'pipeline.pipeline_metadata_group'::regclass
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata_group
            ADD CONSTRAINT pipeline_metadata_group_project_customer_fkey
            FOREIGN KEY (project_id, customer_id)
            REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'pipeline_metadata_group_mapping_group_project_fkey'
          AND conrelid = 'pipeline.pipeline_metadata_group_mapping'::regclass
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata_group_mapping
            ADD CONSTRAINT pipeline_metadata_group_mapping_group_project_fkey
            FOREIGN KEY (group_id, project_id)
            REFERENCES pipeline.pipeline_metadata_group(id, project_id) ON DELETE RESTRICT;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'pipeline_metadata_group_mapping_metadata_project_fkey'
          AND conrelid = 'pipeline.pipeline_metadata_group_mapping'::regclass
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata_group_mapping
            ADD CONSTRAINT pipeline_metadata_group_mapping_metadata_project_fkey
            FOREIGN KEY (id, project_id)
            REFERENCES pipeline.pipeline_metadata(id, project_id) ON DELETE RESTRICT;
    END IF;
END
$constraints$;

CREATE INDEX IF NOT EXISTS pipeline_metadata_customer_project_updated_idx
    ON pipeline.pipeline_metadata (customer_id, project_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS pipeline_metadata_group_customer_project_updated_idx
    ON pipeline.pipeline_metadata_group (customer_id, project_id, updated_at DESC);

\ir 20260804_dittoe_project_ownership_issue_42_functions.sql

COMMIT;
