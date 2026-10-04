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

CREATE OR REPLACE FUNCTION finance.execution_license_import(params jsonb)
RETURNS jsonb
LANGUAGE plpgsql
AS $$
DECLARE
    v_license_id uuid;
    v_license_type text := NULLIF(params->>'licenseType', '');
    v_customer_id text := NULLIF(params->>'customerId', '');
    v_installation_id text := NULLIF(params->>'installationId', '');
    v_total_credits bigint;
    v_valid_from timestamptz;
    v_valid_until timestamptz;
    v_issued_at timestamptz;
    v_key_id text := NULLIF(params->>'keyId', '');
    v_metadata jsonb := COALESCE(params->'metadata', '{}'::jsonb);
    v_existing_total_credits bigint;
    v_existing_reserved bigint;
    v_existing_consumed bigint;
    v_imported_id uuid;
    v_imported_license_type text;
    v_imported_status text;
    v_imported_customer_id text;
    v_imported_installation_id text;
    v_imported_total_credits bigint;
    v_imported_reserved bigint;
    v_imported_consumed bigint;
    v_available bigint;
    v_status_payload jsonb;
BEGIN
    IF to_regclass('finance.execution_license') IS NULL THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'LEDGER_UNAVAILABLE',
            'message', 'finance.execution_license is unavailable'
        );
    END IF;

    BEGIN
        v_license_id := NULLIF(params->>'licenseId', '')::uuid;
    EXCEPTION WHEN others THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'Invalid license id'
        );
    END;

    IF v_license_type NOT IN ('local_trial', 'local_production') THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'License type is not importable as a local execution license'
        );
    END IF;

    IF v_customer_id IS NULL OR v_installation_id IS NULL THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'Customer id and installation id are required'
        );
    END IF;

    BEGIN
        v_total_credits := NULLIF(params->>'totalCredits', '')::bigint;
    EXCEPTION WHEN others THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'Invalid total credits'
        );
    END;

    IF v_total_credits IS NULL OR v_total_credits < 0 THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'Total credits must be non-negative'
        );
    END IF;

    BEGIN
        v_valid_from := NULLIF(params->>'validFrom', '')::timestamptz;
        v_valid_until := NULLIF(params->>'validUntil', '')::timestamptz;
        v_issued_at := NULLIF(params->>'issuedAt', '')::timestamptz;
    EXCEPTION WHEN others THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'Invalid license timestamps'
        );
    END;

    IF v_valid_from IS NULL OR v_issued_at IS NULL THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'validFrom and issuedAt are required'
        );
    END IF;

    IF v_valid_until IS NOT NULL AND v_valid_until <= v_valid_from THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'INVALID_TOKEN',
            'message', 'validUntil must be after validFrom'
        );
    END IF;

    SELECT total_credits, credits_reserved, credits_consumed
    INTO v_existing_total_credits, v_existing_reserved, v_existing_consumed
    FROM finance.execution_license
    WHERE id = v_license_id
    FOR UPDATE;

    IF FOUND AND v_total_credits < (v_existing_reserved + v_existing_consumed) THEN
        RETURN jsonb_build_object(
            'imported', false,
            'reason', 'LICENSE_CREDIT_REDUCTION_BLOCKED',
            'message', 'Imported total credits cannot be less than reserved plus consumed credits',
            'credits', jsonb_build_object(
                'total', v_existing_total_credits,
                'reserved', v_existing_reserved,
                'consumed', v_existing_consumed,
                'available', GREATEST(v_existing_total_credits - v_existing_reserved - v_existing_consumed, 0)
            )
        );
    END IF;

    INSERT INTO finance.execution_license (
        id,
        license_type,
        status,
        customer_id,
        installation_id,
        total_credits,
        valid_from,
        valid_until,
        metadata
    ) VALUES (
        v_license_id,
        v_license_type,
        'active',
        v_customer_id,
        v_installation_id,
        v_total_credits,
        v_valid_from,
        v_valid_until,
        v_metadata
            || jsonb_build_object(
                'importedAt', now(),
                'issuedAt', v_issued_at,
                'keyId', v_key_id,
                'source', 'local_license_import'
            )
    )
    ON CONFLICT (id) DO UPDATE
    SET license_type = EXCLUDED.license_type,
        status = 'active',
        customer_id = EXCLUDED.customer_id,
        installation_id = EXCLUDED.installation_id,
        total_credits = EXCLUDED.total_credits,
        valid_from = EXCLUDED.valid_from,
        valid_until = EXCLUDED.valid_until,
        metadata = execution_license.metadata
            || EXCLUDED.metadata
            || jsonb_build_object('reimportedAt', now()),
        updated_at = now();

    UPDATE finance.execution_license
    SET status = 'expired',
        updated_at = now(),
        metadata = metadata || jsonb_build_object(
            'expiredByLicenseImport', v_license_id,
            'expiredAt', now()
        )
    WHERE id <> v_license_id
      AND installation_id = v_installation_id
      AND status = 'active'
      AND license_type IN ('local_trial', 'local_production');

    SELECT
        id,
        license_type,
        status,
        customer_id,
        installation_id,
        total_credits,
        credits_reserved,
        credits_consumed
    INTO
        v_imported_id,
        v_imported_license_type,
        v_imported_status,
        v_imported_customer_id,
        v_imported_installation_id,
        v_imported_total_credits,
        v_imported_reserved,
        v_imported_consumed
    FROM finance.execution_license
    WHERE id = v_license_id;

    v_available := GREATEST(
        v_imported_total_credits - v_imported_reserved - v_imported_consumed,
        0
    );

    IF to_regprocedure('finance.execution_credit_status(jsonb)') IS NOT NULL THEN
        SELECT finance.execution_credit_status(jsonb_build_object('licenseId', v_imported_id::text))
        INTO v_status_payload;
    ELSE
        v_status_payload := jsonb_build_object(
            'mode', 'local',
            'ledgerAvailable', true,
            'enforcementActive', true,
            'license', jsonb_build_object(
                'id', v_imported_id,
                'licenseType', v_imported_license_type,
                'status', v_imported_status,
                'customerId', v_imported_customer_id,
                'installationId', v_imported_installation_id
            ),
            'credits', jsonb_build_object(
                'total', v_imported_total_credits,
                'reserved', v_imported_reserved,
                'consumed', v_imported_consumed,
                'available', v_available
            ),
            'upgrade', jsonb_build_object(
                'required', false,
                'action', 'contact_everyarrow',
                'localUpgradeAvailable', true,
                'cloudUpgradeAvailable', true
            )
        );
    END IF;

    RETURN jsonb_build_object(
        'imported', true,
        'licenseId', v_imported_id,
        'licenseType', v_imported_license_type,
        'status', v_imported_status,
        'customerId', v_imported_customer_id,
        'installationId', v_imported_installation_id,
        'credits', jsonb_build_object(
            'total', v_imported_total_credits,
            'reserved', v_imported_reserved,
            'consumed', v_imported_consumed,
            'available', v_available
        ),
        'statusPayload', v_status_payload
    );
END;
$$;
