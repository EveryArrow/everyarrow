\set ON_ERROR_STOP on

BEGIN;

CREATE OR REPLACE FUNCTION app_security.principal_select_by_customer_id(params json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = app_security, public
AS $$
DECLARE
    v_customer json;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    IF v_customer_id IS NULL THEN
        v_customer := app_security.resolve_customer_scope(params);
        v_customer_id := NULLIF(v_customer->>'customer_id', '')::uuid;
    END IF;

    SELECT COALESCE(json_agg(row_to_json(principal_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT
            principal.principal_id,
            principal.principal_type,
            principal.display_name,
            principal.customer_id,
            principal.customer_principal_id,
            principal.email,
            principal.auth_provider,
            principal.auth_provider_subject,
            principal.job_title,
            principal.created_at,
            principal.updated_at,
            principal.is_active_row,
            COALESCE(policy_principal.source_reference = ANY (ARRAY[
                'bootstrap:platform_customer',
                'bootstrap:event_manager_service_worker',
                'bootstrap:installation_owner'
            ]::text[]), false) AS is_bootstrap_principal,
            NOT COALESCE(policy_principal.source_reference = ANY (ARRAY[
                'bootstrap:platform_customer',
                'bootstrap:event_manager_service_worker',
                'bootstrap:installation_owner'
            ]::text[]), false) AS is_deletable
        FROM app_security.active_principal AS principal
        JOIN app_security.principal AS policy_principal
          ON policy_principal.id = principal.principal_id
        WHERE principal.customer_id = v_customer_id
        ORDER BY principal.email
    ) AS principal_row;

    RETURN v_result;
END;
$$;

COMMENT ON FUNCTION app_security.principal_select_by_customer_id(params json) IS
    'Lists active customer principals with server-owned bootstrap and deletion policy fields.';

CREATE OR REPLACE FUNCTION app_security.principal_delete(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = app_security, public
AS $$
DECLARE
    v_principal_id uuid := COALESCE(NULLIF(p_data->>'principal_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_source_reference text;
BEGIN
    IF v_principal_id IS NULL THEN
        RETURN json_build_object(
            'status', 'error',
            'code', 'PRINCIPAL_ID_REQUIRED',
            'message', 'A principal identifier is required.'
        );
    END IF;

    SELECT principal.source_reference
    INTO v_source_reference
    FROM app_security.principal AS principal
    WHERE principal.id = v_principal_id
      AND principal.is_active_row
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN json_build_object(
            'status', 'error',
            'code', 'PRINCIPAL_NOT_FOUND',
            'message', 'The active principal was not found.'
        );
    END IF;

    IF COALESCE(v_source_reference = ANY (ARRAY[
        'bootstrap:platform_customer',
        'bootstrap:event_manager_service_worker',
        'bootstrap:installation_owner'
    ]::text[]), false) THEN
        RETURN json_build_object(
            'status', 'error',
            'code', 'REQUIRED_INSTALLATION_PRINCIPAL',
            'message', 'This principal is required by the installation and cannot be deleted.'
        );
    END IF;

    UPDATE app_security.principal
    SET is_active_row = false,
        updated_at = now()
    WHERE id = v_principal_id;

    UPDATE app_security.principal_identity
    SET is_active_row = false,
        updated_at = now()
    WHERE principal_id = v_principal_id;

    UPDATE app_security.principal_credential
    SET is_active_row = false,
        updated_at = now()
    WHERE principal_id = v_principal_id;

    RETURN json_build_object(
        'status', 'success',
        'message', 'Principal soft-deleted successfully'
    );
END;
$$;

COMMENT ON FUNCTION app_security.principal_delete(p_data json) IS
    'Soft-deletes an eligible principal and rejects installer-required bootstrap principals.';

COMMIT;
