CREATE SCHEMA IF NOT EXISTS finance;

CREATE OR REPLACE FUNCTION finance.execution_credit_status(params jsonb)
RETURNS jsonb
LANGUAGE plpgsql
AS $$
DECLARE
    v_license_id uuid;
    v_customer_id text := NULLIF(params->>'customerId', '');
    v_installation_id text := NULLIF(params->>'installationId', '');
    v_license finance.execution_license%ROWTYPE;
    v_available bigint := 0;
    v_reason text;
    v_message text;
    v_upgrade_required boolean := false;
BEGIN
    BEGIN
        v_license_id := NULLIF(params->>'licenseId', '')::uuid;
    EXCEPTION WHEN invalid_text_representation THEN
        RETURN jsonb_build_object(
            'mode', 'local',
            'ledgerAvailable', true,
            'enforcementActive', true,
            'reason', 'LICENSE_REQUIRED',
            'message', 'Invalid license id',
            'license', jsonb_build_object(),
            'credits', jsonb_build_object(
                'total', 0,
                'reserved', 0,
                'consumed', 0,
                'available', 0
            ),
            'upgrade', jsonb_build_object(
                'required', true,
                'action', 'contact_everyarrow',
                'reason', 'LICENSE_REQUIRED',
                'message', 'Invalid license id',
                'localUpgradeAvailable', true,
                'cloudUpgradeAvailable', true
            )
        );
    END;

    SELECT *
    INTO v_license
    FROM finance.execution_license
    WHERE (v_license_id IS NOT NULL AND id = v_license_id)
       OR (v_license_id IS NULL AND v_installation_id IS NOT NULL AND installation_id = v_installation_id)
       OR (v_license_id IS NULL AND v_installation_id IS NULL AND v_customer_id IS NOT NULL AND customer_id = v_customer_id)
    ORDER BY
        CASE WHEN status = 'active' THEN 0 ELSE 1 END,
        valid_until NULLS LAST,
        created_at
    LIMIT 1;

    IF NOT FOUND THEN
        RETURN jsonb_build_object(
            'mode', 'local',
            'ledgerAvailable', true,
            'enforcementActive', true,
            'reason', 'LICENSE_REQUIRED',
            'message', 'No active execution license was found',
            'license', jsonb_build_object(),
            'credits', jsonb_build_object(
                'total', 0,
                'reserved', 0,
                'consumed', 0,
                'available', 0
            ),
            'upgrade', jsonb_build_object(
                'required', true,
                'action', 'contact_everyarrow',
                'reason', 'LICENSE_REQUIRED',
                'message', 'No active execution license was found',
                'localUpgradeAvailable', true,
                'cloudUpgradeAvailable', true
            )
        );
    END IF;

    v_available := GREATEST(v_license.total_credits - v_license.credits_reserved - v_license.credits_consumed, 0);

    IF v_license.status <> 'active'
       OR v_license.valid_from > now()
       OR (v_license.valid_until IS NOT NULL AND v_license.valid_until <= now()) THEN
        v_reason := 'LICENSE_EXPIRED';
        v_message := 'Execution license is not active';
        v_upgrade_required := true;
    ELSIF v_available <= 0 THEN
        v_reason := 'CREDITS_EXHAUSTED';
        v_message := 'Execution credits exhausted';
        v_upgrade_required := true;
    END IF;

    RETURN jsonb_strip_nulls(jsonb_build_object(
        'mode', 'local',
        'ledgerAvailable', true,
        'enforcementActive', true,
        'reason', v_reason,
        'message', v_message,
        'license', jsonb_build_object(
            'id', v_license.id,
            'licenseType', v_license.license_type,
            'status', v_license.status,
            'customerId', v_license.customer_id,
            'installationId', v_license.installation_id,
            'validFrom', v_license.valid_from,
            'validUntil', v_license.valid_until
        ),
        'credits', jsonb_build_object(
            'total', v_license.total_credits,
            'reserved', v_license.credits_reserved,
            'consumed', v_license.credits_consumed,
            'available', v_available
        ),
        'upgrade', jsonb_build_object(
            'required', v_upgrade_required,
            'action', 'contact_everyarrow',
            'reason', v_reason,
            'message', v_message,
            'localUpgradeAvailable', true,
            'cloudUpgradeAvailable', true
        )
    ));
END;
$$;

CREATE OR REPLACE FUNCTION finance.execution_usage_summary(params jsonb)
RETURNS jsonb
LANGUAGE plpgsql
AS $$
DECLARE
    v_license_id uuid;
    v_customer_id text := NULLIF(params->>'customerId', '');
    v_installation_id text := NULLIF(params->>'installationId', '');
    v_from timestamptz;
    v_to timestamptz;
    v_license finance.execution_license%ROWTYPE;
    v_totals jsonb;
    v_by_execution_type jsonb;
    v_by_service_type jsonb;
BEGIN
    BEGIN
        v_license_id := NULLIF(params->>'licenseId', '')::uuid;
    EXCEPTION WHEN invalid_text_representation THEN
        v_license_id := NULL;
    END;

    BEGIN
        v_from := NULLIF(params->>'from', '')::timestamptz;
    EXCEPTION WHEN others THEN
        v_from := NULL;
    END;

    BEGIN
        v_to := NULLIF(params->>'to', '')::timestamptz;
    EXCEPTION WHEN others THEN
        v_to := NULL;
    END;

    SELECT *
    INTO v_license
    FROM finance.execution_license
    WHERE (v_license_id IS NOT NULL AND id = v_license_id)
       OR (v_license_id IS NULL AND v_installation_id IS NOT NULL AND installation_id = v_installation_id)
       OR (v_license_id IS NULL AND v_installation_id IS NULL AND v_customer_id IS NOT NULL AND customer_id = v_customer_id)
    ORDER BY
        CASE WHEN status = 'active' THEN 0 ELSE 1 END,
        valid_until NULLS LAST,
        created_at
    LIMIT 1;

    IF NOT FOUND THEN
        RETURN jsonb_build_object(
            'mode', 'local',
            'ledgerAvailable', true,
            'enforcementActive', true,
            'reason', 'LICENSE_REQUIRED',
            'message', 'No active execution license was found',
            'totalEvents', 0,
            'creditsCharged', 0,
            'rowsRead', 0,
            'rowsWritten', 0,
            'succeeded', 0,
            'failed', 0,
            'byExecutionType', jsonb_build_array(),
            'byServiceType', jsonb_build_array()
        );
    END IF;

    WITH events AS (
        SELECT
            r.execution_type,
            r.service_type,
            e.outcome,
            e.credits_charged,
            e.rows_read,
            e.rows_written,
            e.occurred_at
        FROM finance.execution_usage_event e
        JOIN finance.execution_credit_reservation r
          ON r.id = e.reservation_id
        WHERE e.license_id = v_license.id
          AND (v_from IS NULL OR e.occurred_at >= v_from)
          AND (v_to IS NULL OR e.occurred_at < v_to)
    ),
    totals AS (
        SELECT
            COUNT(*)::bigint AS total_events,
            COALESCE(SUM(credits_charged), 0)::bigint AS credits_charged,
            COALESCE(SUM(rows_read), 0)::bigint AS rows_read,
            COALESCE(SUM(rows_written), 0)::bigint AS rows_written,
            COUNT(*) FILTER (WHERE outcome = 'SUCCEEDED')::bigint AS succeeded,
            COUNT(*) FILTER (WHERE outcome = 'FAILED')::bigint AS failed
        FROM events
    ),
    execution_groups AS (
        SELECT
            COALESCE(jsonb_agg(jsonb_build_object(
                'key', execution_type,
                'executionType', execution_type,
                'eventCount', event_count,
                'creditsCharged', credits_charged,
                'rowsRead', rows_read,
                'rowsWritten', rows_written
            ) ORDER BY credits_charged DESC, execution_type), jsonb_build_array()) AS data
        FROM (
            SELECT
                execution_type,
                COUNT(*)::bigint AS event_count,
                COALESCE(SUM(credits_charged), 0)::bigint AS credits_charged,
                COALESCE(SUM(rows_read), 0)::bigint AS rows_read,
                COALESCE(SUM(rows_written), 0)::bigint AS rows_written
            FROM events
            GROUP BY execution_type
        ) grouped
    ),
    service_groups AS (
        SELECT
            COALESCE(jsonb_agg(jsonb_build_object(
                'key', COALESCE(service_type, 'unknown'),
                'serviceType', service_type,
                'eventCount', event_count,
                'creditsCharged', credits_charged,
                'rowsRead', rows_read,
                'rowsWritten', rows_written
            ) ORDER BY credits_charged DESC, service_type), jsonb_build_array()) AS data
        FROM (
            SELECT
                service_type,
                COUNT(*)::bigint AS event_count,
                COALESCE(SUM(credits_charged), 0)::bigint AS credits_charged,
                COALESCE(SUM(rows_read), 0)::bigint AS rows_read,
                COALESCE(SUM(rows_written), 0)::bigint AS rows_written
            FROM events
            GROUP BY service_type
        ) grouped
    )
    SELECT
        jsonb_build_object(
            'totalEvents', totals.total_events,
            'creditsCharged', totals.credits_charged,
            'rowsRead', totals.rows_read,
            'rowsWritten', totals.rows_written,
            'succeeded', totals.succeeded,
            'failed', totals.failed
        ),
        execution_groups.data,
        service_groups.data
    INTO v_totals, v_by_execution_type, v_by_service_type
    FROM totals, execution_groups, service_groups;

    RETURN jsonb_strip_nulls(jsonb_build_object(
        'mode', 'local',
        'ledgerAvailable', true,
        'enforcementActive', true,
        'licenseId', v_license.id,
        'from', v_from,
        'to', v_to,
        'totalEvents', COALESCE((v_totals->>'totalEvents')::bigint, 0),
        'creditsCharged', COALESCE((v_totals->>'creditsCharged')::bigint, 0),
        'rowsRead', COALESCE((v_totals->>'rowsRead')::bigint, 0),
        'rowsWritten', COALESCE((v_totals->>'rowsWritten')::bigint, 0),
        'succeeded', COALESCE((v_totals->>'succeeded')::bigint, 0),
        'failed', COALESCE((v_totals->>'failed')::bigint, 0),
        'byExecutionType', COALESCE(v_by_execution_type, jsonb_build_array()),
        'byServiceType', COALESCE(v_by_service_type, jsonb_build_array())
    ));
END;
$$;
