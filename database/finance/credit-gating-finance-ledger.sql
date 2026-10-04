BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE SCHEMA IF NOT EXISTS finance;

CREATE TABLE IF NOT EXISTS finance.execution_license (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    license_type text NOT NULL,
    status text NOT NULL,
    customer_id text,
    installation_id text,
    total_credits bigint NOT NULL DEFAULT 0,
    credits_reserved bigint NOT NULL DEFAULT 0,
    credits_consumed bigint NOT NULL DEFAULT 0,
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT execution_license_status_check
        CHECK (status IN ('active', 'expired', 'revoked', 'suspended')),
    CONSTRAINT execution_license_type_check
        CHECK (license_type IN ('local_trial', 'local_production', 'cloud')),
    CONSTRAINT execution_license_credit_counts_check
        CHECK (total_credits >= 0 AND credits_reserved >= 0 AND credits_consumed >= 0),
    CONSTRAINT execution_license_identity_check
        CHECK (customer_id IS NOT NULL OR installation_id IS NOT NULL)
);

CREATE INDEX IF NOT EXISTS execution_license_installation_idx
    ON finance.execution_license (installation_id)
    WHERE installation_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS execution_license_customer_idx
    ON finance.execution_license (customer_id)
    WHERE customer_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS execution_license_active_idx
    ON finance.execution_license (status, valid_from, valid_until);

-- Fail the apply atomically if legacy balances violate conservation. Reconcile
-- those records explicitly; never repair customer balances by clamping them.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'finance.execution_license'::regclass
          AND conname = 'execution_license_balance_check'
    ) THEN
        ALTER TABLE finance.execution_license
            ADD CONSTRAINT execution_license_balance_check
            CHECK (credits_consumed <= total_credits
                AND credits_reserved <= total_credits - credits_consumed) NOT VALID;
    END IF;
END;
$$;
ALTER TABLE finance.execution_license VALIDATE CONSTRAINT execution_license_balance_check;

CREATE TABLE IF NOT EXISTS finance.execution_credit_reservation (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    license_id uuid NOT NULL REFERENCES finance.execution_license(id),
    execution_type text NOT NULL,
    service_type text,
    customer_id text,
    installation_id text,
    credits_reserved bigint NOT NULL,
    status text NOT NULL DEFAULT 'RESERVED',
    reserved_at timestamptz NOT NULL DEFAULT now(),
    finalized_at timestamptz,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT execution_credit_reservation_status_check
        CHECK (status IN ('RESERVED', 'FINALIZED')),
    CONSTRAINT execution_credit_reservation_credits_check
        CHECK (credits_reserved >= 0)
);

CREATE INDEX IF NOT EXISTS execution_credit_reservation_license_idx
    ON finance.execution_credit_reservation (license_id, reserved_at DESC);

CREATE INDEX IF NOT EXISTS execution_credit_reservation_status_idx
    ON finance.execution_credit_reservation (status, reserved_at DESC);

CREATE TABLE IF NOT EXISTS finance.execution_usage_event (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    reservation_id uuid NOT NULL REFERENCES finance.execution_credit_reservation(id),
    license_id uuid NOT NULL REFERENCES finance.execution_license(id),
    outcome text NOT NULL,
    credits_charged bigint NOT NULL,
    rows_read bigint NOT NULL DEFAULT 0,
    rows_written bigint NOT NULL DEFAULT 0,
    message text,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT execution_usage_event_outcome_check
        CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT execution_usage_event_counts_check
        CHECK (credits_charged >= 0 AND rows_read >= 0 AND rows_written >= 0)
);

CREATE INDEX IF NOT EXISTS execution_usage_event_reservation_idx
    ON finance.execution_usage_event (reservation_id);

CREATE UNIQUE INDEX IF NOT EXISTS execution_usage_event_one_per_reservation_idx
    ON finance.execution_usage_event (reservation_id);

CREATE INDEX IF NOT EXISTS execution_usage_event_license_idx
    ON finance.execution_usage_event (license_id, occurred_at DESC);

CREATE OR REPLACE FUNCTION finance.execution_credit_reserve(params jsonb)
RETURNS jsonb
LANGUAGE plpgsql
AS $$
DECLARE
    v_license_id uuid;
    v_customer_id text := NULLIF(params->>'customerId', '');
    v_installation_id text := NULLIF(params->>'installationId', '');
    v_execution_type text := COALESCE(NULLIF(params->>'executionType', ''), 'INTERNAL_SERVICE_CALL');
    v_service_type text := NULLIF(params->>'serviceType', '');
    v_credits_required bigint := COALESCE(NULLIF(params->>'creditsRequired', '')::bigint, 0);
    v_license finance.execution_license%ROWTYPE;
    v_available bigint;
    v_reservation_id uuid;
BEGIN
    BEGIN
        v_license_id := NULLIF(params->>'licenseId', '')::uuid;
    EXCEPTION WHEN invalid_text_representation THEN
        RETURN jsonb_build_object(
            'allowed', false,
            'reason', 'LICENSE_REQUIRED',
            'creditsRequired', v_credits_required,
            'creditsAvailable', 0,
            'message', 'Invalid license id'
        );
    END;

    IF v_credits_required < 0 THEN
        RAISE EXCEPTION 'creditsRequired must be non-negative' USING ERRCODE = '22023';
    END IF;

    IF v_customer_id IS NULL OR v_installation_id IS NULL THEN
        RETURN jsonb_build_object(
            'allowed', false, 'reason', 'LICENSE_REQUIRED',
            'creditsRequired', v_credits_required, 'creditsAvailable', 0,
            'message', 'Customer and installation identity are required');
    END IF;

    SELECT *
    INTO v_license
    FROM finance.execution_license
    WHERE customer_id = v_customer_id
      AND installation_id = v_installation_id
      AND (v_license_id IS NULL OR id = v_license_id)
    ORDER BY
        CASE WHEN status = 'active' THEN 0 ELSE 1 END,
        valid_until NULLS LAST,
        created_at
    LIMIT 1
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN jsonb_build_object(
            'allowed', false,
            'reason', 'LICENSE_REQUIRED',
            'creditsRequired', v_credits_required,
            'creditsAvailable', 0,
            'message', 'No active execution license was found'
        );
    END IF;

    IF v_license.status <> 'active'
       OR v_license.valid_from > now()
       OR (v_license.valid_until IS NOT NULL AND v_license.valid_until <= now()) THEN
        RETURN jsonb_build_object(
            'allowed', false,
            'reason', 'LICENSE_EXPIRED',
            'creditsRequired', v_credits_required,
            'creditsAvailable', GREATEST(v_license.total_credits - v_license.credits_reserved - v_license.credits_consumed, 0),
            'message', 'Execution license is not active'
        );
    END IF;

    v_available := GREATEST(v_license.total_credits - v_license.credits_reserved - v_license.credits_consumed, 0);
    IF v_available < v_credits_required THEN
        RETURN jsonb_build_object(
            'allowed', false,
            'reason', 'CREDITS_EXHAUSTED',
            'creditsRequired', v_credits_required,
            'creditsAvailable', v_available,
            'message', 'Execution credits exhausted'
        );
    END IF;

    v_reservation_id := gen_random_uuid();

    INSERT INTO finance.execution_credit_reservation (
        id,
        license_id,
        execution_type,
        service_type,
        customer_id,
        installation_id,
        credits_reserved,
        metadata
    ) VALUES (
        v_reservation_id,
        v_license.id,
        v_execution_type,
        v_service_type,
        v_customer_id,
        v_installation_id,
        v_credits_required,
        jsonb_build_object('request', params, 'reservedAt', now())
    );

    UPDATE finance.execution_license
    SET credits_reserved = credits_reserved + v_credits_required,
        updated_at = now()
    WHERE id = v_license.id;

    RETURN jsonb_build_object(
        'allowed', true,
        'reservationId', v_reservation_id,
        'creditsRequired', v_credits_required,
        'creditsAvailable', v_available - v_credits_required,
        'creditsReserved', v_credits_required
    );
END;
$$;

CREATE OR REPLACE FUNCTION finance.execution_credit_finalize(params jsonb)
RETURNS jsonb
LANGUAGE plpgsql
AS $$
DECLARE
    v_reservation_id uuid := NULLIF(params->>'reservationId', '')::uuid;
    v_customer_id text := NULLIF(params->>'customerId', '');
    v_installation_id text := NULLIF(params->>'installationId', '');
    v_outcome text := COALESCE(NULLIF(params->>'outcome', ''), 'FAILED');
    v_rows_read bigint := COALESCE(NULLIF(params->>'rowsRead', '')::bigint, 0);
    v_rows_written bigint := COALESCE(NULLIF(params->>'rowsWritten', '')::bigint, 0);
    v_message text := NULLIF(params->>'message', '');
    v_reservation finance.execution_credit_reservation%ROWTYPE;
    v_license finance.execution_license%ROWTYPE;
    v_existing_usage finance.execution_usage_event%ROWTYPE;
    v_usage_event_id uuid;
    v_credits_charged bigint;
    v_available bigint;
BEGIN
    IF v_customer_id IS NULL OR v_installation_id IS NULL THEN
        RAISE EXCEPTION 'Customer and installation identity are required' USING ERRCODE = '42501';
    END IF;

    SELECT *
    INTO v_reservation
    FROM finance.execution_credit_reservation
    WHERE id = v_reservation_id
      AND customer_id = v_customer_id
      AND installation_id = v_installation_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Execution credit reservation unavailable for this identity' USING ERRCODE = '42501';
    END IF;

    v_credits_charged := COALESCE(NULLIF(params->>'creditsCharged', '')::bigint, v_reservation.credits_reserved);
    IF v_credits_charged < 0 OR v_credits_charged > v_reservation.credits_reserved
       OR v_rows_read < 0 OR v_rows_written < 0
       OR v_outcome NOT IN ('SUCCEEDED', 'FAILED') THEN
        RAISE EXCEPTION 'Invalid settlement or charge exceeds reserved credits' USING ERRCODE = '22023';
    END IF;

    IF v_reservation.status = 'FINALIZED' THEN
        SELECT *
        INTO v_existing_usage
        FROM finance.execution_usage_event
        WHERE reservation_id = v_reservation.id
        ORDER BY occurred_at DESC
        LIMIT 1;

        IF FOUND THEN
            IF v_existing_usage.outcome <> v_outcome
               OR v_existing_usage.credits_charged <> v_credits_charged
               OR v_existing_usage.rows_read <> v_rows_read
               OR v_existing_usage.rows_written <> v_rows_written THEN
                RAISE EXCEPTION 'Conflicting execution credit finalization' USING ERRCODE = '22023';
            END IF;
            SELECT *
            INTO v_license
            FROM finance.execution_license
            WHERE id = v_reservation.license_id;

            RETURN jsonb_build_object(
                'usageEventId', v_existing_usage.id,
                'reservationId', v_reservation.id,
                'outcome', v_existing_usage.outcome,
                'creditsCharged', v_existing_usage.credits_charged,
                'creditsAvailable', GREATEST(v_license.total_credits - v_license.credits_reserved - v_license.credits_consumed, 0)
            );
        END IF;
        RAISE EXCEPTION 'Finalized reservation has no usage event' USING ERRCODE = '23514';
    END IF;

    SELECT *
    INTO v_license
    FROM finance.execution_license
    WHERE id = v_reservation.license_id
      AND customer_id = v_customer_id
      AND installation_id = v_installation_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Execution license % was not found', v_reservation.license_id;
    END IF;

    IF v_license.credits_reserved < v_reservation.credits_reserved THEN
        RAISE EXCEPTION 'Reservation exceeds ledger reserved balance' USING ERRCODE = '23514';
    END IF;

    v_usage_event_id := gen_random_uuid();

    INSERT INTO finance.execution_usage_event (
        id,
        reservation_id,
        license_id,
        outcome,
        credits_charged,
        rows_read,
        rows_written,
        message,
        metadata
    ) VALUES (
        v_usage_event_id,
        v_reservation.id,
        v_reservation.license_id,
        v_outcome,
        v_credits_charged,
        v_rows_read,
        v_rows_written,
        v_message,
        jsonb_build_object('request', params, 'finalizedAt', now())
    );

    UPDATE finance.execution_credit_reservation
    SET status = 'FINALIZED',
        finalized_at = now(),
        metadata = metadata || jsonb_build_object('finalizedAt', now())
    WHERE id = v_reservation.id;

    UPDATE finance.execution_license
    SET credits_reserved = credits_reserved - v_reservation.credits_reserved,
        credits_consumed = credits_consumed + v_credits_charged,
        updated_at = now()
    WHERE id = v_license.id;

    v_available := GREATEST(
        v_license.total_credits
        - GREATEST(v_license.credits_reserved - v_reservation.credits_reserved, 0)
        - (v_license.credits_consumed + v_credits_charged),
        0
    );

    RETURN jsonb_build_object(
        'usageEventId', v_usage_event_id,
        'reservationId', v_reservation.id,
        'outcome', v_outcome,
        'creditsCharged', v_credits_charged,
        'creditsAvailable', v_available
    );
END;
$$;

COMMIT;

-- Manual local trial seed example:
-- INSERT INTO finance.execution_license (
--     id,
--     license_type,
--     status,
--     customer_id,
--     installation_id,
--     total_credits,
--     metadata
-- ) VALUES (
--     gen_random_uuid(),
--     'local_trial',
--     'active',
--     'local-customer',
--     'replace-with-installation-id',
--     500,
--     jsonb_build_object('seededBy', 'manual', 'seededAt', now())
-- );
