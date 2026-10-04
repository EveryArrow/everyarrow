\set ON_ERROR_STOP on

BEGIN;

ALTER TABLE perch.instrument_execution
    ADD COLUMN IF NOT EXISTS project_id uuid;
ALTER TABLE perch.delete_instrument_execution
    ADD COLUMN IF NOT EXISTS project_id uuid;

-- Backfill only from an authoritative relational link. Display names are never
-- used to guess ownership. Ambiguous legacy units remain explicitly unscoped.
WITH mapped_execution AS (
    SELECT execution.id, (array_agg(DISTINCT group_row.project_id))[1] AS project_id
    FROM perch.instrument_execution execution
    JOIN pipeline.pipeline_metadata_group group_row
      ON group_row.instrument_unit_id = execution.instrument_unit_id
     AND group_row.customer_id = execution.customer_id
    GROUP BY execution.id
    HAVING count(DISTINCT group_row.project_id) = 1
)
UPDATE perch.instrument_execution execution
SET project_id = mapped.project_id
FROM mapped_execution mapped
WHERE execution.id = mapped.id
  AND execution.project_id IS NULL;

WITH RECURSIVE inherited_project AS (
    SELECT execution.id, execution.project_id
    FROM perch.instrument_execution execution
    WHERE execution.project_id IS NOT NULL
    UNION ALL
    SELECT child.id, parent.project_id
    FROM perch.instrument_execution child
    JOIN inherited_project parent ON parent.id = child.parent_id
    WHERE child.project_id IS NULL
)
UPDATE perch.instrument_execution execution
SET project_id = inherited.project_id
FROM inherited_project inherited
WHERE execution.id = inherited.id
  AND execution.project_id IS NULL;

WITH mapped_deleted_execution AS (
    SELECT execution.id, (array_agg(DISTINCT group_row.project_id))[1] AS project_id
    FROM perch.delete_instrument_execution execution
    JOIN pipeline.pipeline_metadata_group group_row
      ON group_row.instrument_unit_id = execution.instrument_unit_id
     AND group_row.customer_id = execution.customer_id
    GROUP BY execution.id
    HAVING count(DISTINCT group_row.project_id) = 1
)
UPDATE perch.delete_instrument_execution execution
SET project_id = mapped.project_id
FROM mapped_deleted_execution mapped
WHERE execution.id = mapped.id
  AND execution.project_id IS NULL;

DO $constraints$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'instrument_execution_project_customer_check'
          AND conrelid = 'perch.instrument_execution'::regclass
    ) THEN
        ALTER TABLE perch.instrument_execution
            ADD CONSTRAINT instrument_execution_project_customer_check
            CHECK (project_id IS NULL OR customer_id IS NOT NULL);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'instrument_execution_project_customer_fkey'
          AND conrelid = 'perch.instrument_execution'::regclass
    ) THEN
        ALTER TABLE perch.instrument_execution
            ADD CONSTRAINT instrument_execution_project_customer_fkey
            FOREIGN KEY (project_id, customer_id)
            REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'delete_instrument_execution_project_customer_check'
          AND conrelid = 'perch.delete_instrument_execution'::regclass
    ) THEN
        ALTER TABLE perch.delete_instrument_execution
            ADD CONSTRAINT delete_instrument_execution_project_customer_check
            CHECK (project_id IS NULL OR customer_id IS NOT NULL);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'delete_instrument_execution_project_customer_fkey'
          AND conrelid = 'perch.delete_instrument_execution'::regclass
    ) THEN
        ALTER TABLE perch.delete_instrument_execution
            ADD CONSTRAINT delete_instrument_execution_project_customer_fkey
            FOREIGN KEY (project_id, customer_id)
            REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;
    END IF;
END
$constraints$;

CREATE INDEX IF NOT EXISTS instrument_execution_project_start_idx
    ON perch.instrument_execution (customer_id, project_id, start_time DESC);
CREATE INDEX IF NOT EXISTS delete_instrument_execution_project_start_idx
    ON perch.delete_instrument_execution (customer_id, project_id, start_time DESC);

\ir 20260804_perch_project_correlation_issue_44_functions.sql

COMMIT;
