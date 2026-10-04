BEGIN;
CREATE TABLE IF NOT EXISTS pipeline.wizard_operation (
    customer_id uuid NOT NULL,
    request_id uuid NOT NULL,
    fingerprint text NOT NULL,
    kind text NOT NULL CHECK (kind IN ('SAVE', 'REVIEW')),
    completed_steps integer NOT NULL DEFAULT 0,
    total_steps integer NOT NULL CHECK (total_steps > 0),
    result jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, request_id)
);
REVOKE ALL ON pipeline.wizard_operation FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE ON pipeline.wizard_operation TO ea_runtime;
COMMIT;
