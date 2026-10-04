-- Extend the existing customer-scoped wizard receipt; catalogs have no known total.
BEGIN;
ALTER TABLE pipeline.wizard_operation ADD COLUMN IF NOT EXISTS progress_message text;
ALTER TABLE pipeline.wizard_operation DROP CONSTRAINT IF EXISTS wizard_operation_kind_check;
ALTER TABLE pipeline.wizard_operation ADD CONSTRAINT wizard_operation_kind_check
    CHECK (kind IN ('SAVE', 'REVIEW', 'DISCOVERY'));
COMMIT;
