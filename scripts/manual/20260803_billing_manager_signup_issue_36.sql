\set ON_ERROR_STOP on

BEGIN;

INSERT INTO app_security.role_template (
    id, template_key, display_name, default_role_name, scope, description,
    system_managed, ux_visible, assignable_in_ux, mutable_in_ux,
    max_active_assignments, created_at, updated_at, is_active_row
)
VALUES (
    '36b11111-1111-4111-8111-111111111111'::uuid,
    'BILLING_MANAGER',
    'Billing Manager',
    'Billing Manager',
    'CUSTOMER',
    'Customer billing owner with read-only access to execution-credit status and usage summaries.',
    true, true, true, false, 1, now(), now(), true
)
ON CONFLICT (template_key) DO UPDATE
SET display_name = EXCLUDED.display_name,
    default_role_name = EXCLUDED.default_role_name,
    scope = EXCLUDED.scope,
    description = EXCLUDED.description,
    system_managed = EXCLUDED.system_managed,
    ux_visible = EXCLUDED.ux_visible,
    assignable_in_ux = EXCLUDED.assignable_in_ux,
    mutable_in_ux = EXCLUDED.mutable_in_ux,
    max_active_assignments = EXCLUDED.max_active_assignments,
    updated_at = now(),
    is_active_row = true;

CREATE OR REPLACE FUNCTION app_security.enforce_billing_manager_assignment_limit() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    IF COALESCE(NEW.is_active_row, false)
       AND EXISTS (
           SELECT 1
           FROM app_security.role AS role_row
           WHERE role_row.id = NEW.role_id
             AND role_row.is_active_row
             AND role_row.built_in_role_key = 'BILLING_MANAGER'
       )
       AND EXISTS (
           SELECT 1
           FROM app_security.principal_role_assignment AS assignment
           WHERE assignment.role_id = NEW.role_id
             AND assignment.is_active_row
             AND (TG_OP <> 'UPDATE' OR assignment.id <> NEW.id)
       ) THEN
        RAISE EXCEPTION 'BILLING_MANAGER allows at most one active assignment.';
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS app_security_billing_manager_assignment_limit_biu
    ON app_security.principal_role_assignment;
CREATE TRIGGER app_security_billing_manager_assignment_limit_biu
    BEFORE INSERT OR UPDATE ON app_security.principal_role_assignment
    FOR EACH ROW
    EXECUTE FUNCTION app_security.enforce_billing_manager_assignment_limit();

CREATE OR REPLACE FUNCTION app_security.customer_create(payload json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
AS $$
DECLARE
    v_client_id uuid := NULLIF(payload->>'client_id', '')::uuid;
    v_customer_id uuid := COALESCE(NULLIF(payload->>'customer_id', '')::uuid, NULLIF(payload->>'id', '')::uuid, gen_random_uuid());
    v_customer_principal_id uuid := COALESCE(NULLIF(payload->>'principal_id', '')::uuid, gen_random_uuid());
    v_signup_principal_id uuid := NULLIF(payload->>'signup_principal_id', '')::uuid;
    v_billing_template_id uuid;
    v_billing_role_id uuid := gen_random_uuid();
    v_billing_assignment_id uuid := gen_random_uuid();
    v_existing_customer_id uuid;
    v_existing_customer_principal_id uuid;
    v_existing_billing_role_id uuid;
    v_existing_billing_assignment_id uuid;
BEGIN
    IF v_client_id IS NULL OR NOT EXISTS (
        SELECT 1 FROM app_security.client WHERE id = v_client_id AND is_active_row
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Valid client_id is required');
    END IF;

    IF v_signup_principal_id IS NULL OR NOT EXISTS (
        SELECT 1
        FROM app_security.principal
        WHERE id = v_signup_principal_id
          AND is_active_row
          AND is_human
          AND principal_type <> 'customer'
    ) THEN
        RETURN json_build_object(
            'status', 'error',
            'message', 'An active authenticated human signup principal is required'
        );
    END IF;

    SELECT id
    INTO v_billing_template_id
    FROM app_security.role_template
    WHERE template_key = 'BILLING_MANAGER'
      AND is_active_row;

    IF v_billing_template_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Billing Manager template is unavailable');
    END IF;

    IF (
        SELECT count(*)
        FROM app_security.capability
        WHERE is_active_row
          AND capability_name IN (
              'event_manager.api.execution_credit_status',
              'event_manager.api.execution_usage_summary'
          )
    ) <> 2 THEN
        RETURN json_build_object('status', 'error', 'message', 'Billing Manager capabilities are unavailable');
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_signup_principal_id::text, 36));

    SELECT assignment.customer_id,
           customer.principal_id,
           role_row.id,
           assignment.id
    INTO v_existing_customer_id,
         v_existing_customer_principal_id,
         v_existing_billing_role_id,
         v_existing_billing_assignment_id
    FROM app_security.principal_role_assignment AS assignment
    JOIN app_security.role AS role_row
      ON role_row.id = assignment.role_id
     AND role_row.is_active_row
    JOIN app_security.customer AS customer
      ON customer.id = assignment.customer_id
     AND customer.is_active_row
    WHERE assignment.principal_id = v_signup_principal_id
      AND assignment.is_active_row
      AND role_row.role_template_id = v_billing_template_id
      AND role_row.built_in_role_key = 'BILLING_MANAGER'
    ORDER BY assignment.created_at
    LIMIT 1;

    IF v_existing_customer_id IS NOT NULL THEN
        RETURN json_build_object(
            'status', 'success',
            'customer_id', v_existing_customer_id,
            'principal_id', v_existing_customer_principal_id,
            'signup_principal_id', v_signup_principal_id,
            'billing_manager_role_id', v_existing_billing_role_id,
            'billing_manager_assignment_id', v_existing_billing_assignment_id,
            'already_exists', true
        );
    END IF;

    INSERT INTO app_security.principal (
        id, principal_type, display_name, home_customer_id, email,
        auth_provider, auth_provider_subject, job_title, created_at, updated_at,
        is_active_row, is_human, is_internal, source_reference
    ) VALUES (
        v_customer_principal_id, 'customer',
        COALESCE(payload->>'display_name', payload->>'customer_name'), NULL,
        payload->>'email', NULL, NULL, NULL, now(), now(), true, false, false,
        'security.access_control.customer_create'
    );

    INSERT INTO app_security.customer (
        id, principal_id, client_id, customer_name, email, company_name,
        contact_number, created_at, updated_at, is_active_row, has_onboarded
    ) VALUES (
        v_customer_id, v_customer_principal_id, v_client_id,
        payload->>'customer_name', payload->>'email', payload->>'company_name',
        payload->>'contact_number', now(), now(), true, false
    );

    UPDATE app_security.principal
    SET home_customer_id = v_customer_id,
        updated_at = now()
    WHERE id = v_customer_principal_id;

    UPDATE app_security.principal
    SET home_customer_id = v_customer_id,
        updated_at = now()
    WHERE id = v_signup_principal_id
      AND home_customer_id IS NULL;

    INSERT INTO app_security.role (
        id, role_name, role_description, created_at, updated_at,
        created_by_id, last_updated_by_id, is_active_row, scope, customer_id,
        role_template_id, is_system_role, is_assignable_in_ux,
        is_mutable_in_ux, role_origin, built_in_role_key
    ) VALUES (
        v_billing_role_id, 'Billing Manager',
        'Read-only execution-credit status and usage access for the customer billing owner.',
        now(), now(), v_signup_principal_id, v_signup_principal_id, true,
        'CUSTOMER', v_customer_id, v_billing_template_id, true, true, false,
        'BUILT_IN', 'BILLING_MANAGER'
    );

    INSERT INTO app_security.role_capability_mapping (
        id, role_id, customer_id, capability_id, source_secured_item,
        created_at, updated_at, created_by_id, last_updated_by_id, is_active_row
    )
    SELECT gen_random_uuid(), v_billing_role_id, v_customer_id, capability.id,
           capability.capability_name, now(), now(), v_signup_principal_id,
           v_signup_principal_id, true
    FROM app_security.capability AS capability
    WHERE capability.is_active_row
      AND capability.capability_name IN (
          'event_manager.api.execution_credit_status',
          'event_manager.api.execution_usage_summary'
      );

    INSERT INTO app_security.principal_role_assignment (
        id, principal_id, role_id, customer_id, scope_kind, created_at,
        updated_at, created_by_id, last_updated_by_id, is_active_row,
        source_reference
    ) VALUES (
        v_billing_assignment_id, v_signup_principal_id, v_billing_role_id,
        v_customer_id, 'CUSTOMER', now(), now(), v_signup_principal_id,
        v_signup_principal_id, true, 'signup:billing_manager'
    );

    RETURN json_build_object(
        'status', 'success',
        'customer_id', v_customer_id,
        'principal_id', v_customer_principal_id,
        'signup_principal_id', v_signup_principal_id,
        'billing_manager_role_id', v_billing_role_id,
        'billing_manager_assignment_id', v_billing_assignment_id,
        'already_exists', false
    );
END;
$$;

CREATE OR REPLACE FUNCTION app_security.role_create(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
AS $$
DECLARE
    v_id uuid := COALESCE(
        NULLIF(p_data->>'role_id', '')::uuid,
        NULLIF(p_data->>'id', '')::uuid,
        gen_random_uuid()
    );
    v_template_id uuid := NULLIF(p_data->>'role_template_id', '')::uuid;
    v_template_key text := NULLIF(p_data->>'template_key', '');
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_template record;
    v_result json;
BEGIN
    SELECT *
    INTO v_template
    FROM app_security.role_template
    WHERE is_active_row
      AND ux_visible
      AND (
            (v_template_id IS NOT NULL AND id = v_template_id)
         OR (v_template_key IS NOT NULL AND template_key = v_template_key)
          )
    LIMIT 1;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'An active visible role template is required');
    END IF;

    IF v_template.template_key = 'EVERYARROW_ADMIN' THEN
        RETURN json_build_object('status', 'error', 'message', 'EveryArrow Admin role is system-managed');
    END IF;

    IF v_template.scope = 'CUSTOMER' AND v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Customer-scoped roles require customer_id');
    END IF;

    IF v_template.template_key = 'BILLING_MANAGER' AND EXISTS (
        SELECT 1
        FROM app_security.role AS existing
        WHERE existing.customer_id = v_customer_id
          AND existing.role_template_id = v_template.id
          AND existing.is_active_row
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'This customer already has a Billing Manager role');
    END IF;

    INSERT INTO app_security.role (
        id, console_id, role_name, role_description, created_at, updated_at,
        created_by_id, last_updated_by_id, is_active_row, scope, customer_id,
        role_template_id, is_system_role, is_assignable_in_ux,
        is_mutable_in_ux, role_origin, client_role_id, built_in_role_key
    ) VALUES (
        v_id,
        NULLIF(p_data->>'console_id', '')::uuid,
        CASE
            WHEN v_template.mutable_in_ux
                THEN COALESCE(NULLIF(p_data->>'role_name', ''), v_template.default_role_name)
            ELSE v_template.default_role_name
        END,
        CASE
            WHEN v_template.mutable_in_ux
                THEN COALESCE(p_data->>'role_description', v_template.description)
            ELSE v_template.description
        END,
        now(), now(),
        NULLIF(p_data->>'created_by_id', '')::uuid,
        NULLIF(p_data->>'last_updated_by_id', '')::uuid,
        true,
        v_template.scope,
        v_customer_id,
        v_template.id,
        v_template.system_managed AND NOT v_template.mutable_in_ux,
        v_template.assignable_in_ux,
        v_template.mutable_in_ux,
        CASE
            WHEN v_template.system_managed AND NOT v_template.mutable_in_ux THEN 'BUILT_IN'
            ELSE 'CLIENT'
        END,
        v_id,
        CASE
            WHEN v_template.system_managed AND NOT v_template.mutable_in_ux THEN v_template.template_key
            ELSE NULL
        END
    )
    RETURNING row_to_json(role) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;

-- Existing customers are backfilled only when an active human assignment has
-- explicit installation-owner provenance. Other customers remain unchanged
-- until ownership provenance is established through the signup flow.
WITH proven_owner AS (
    SELECT DISTINCT ON (assignment.customer_id)
           assignment.customer_id,
           assignment.principal_id
    FROM app_security.principal_role_assignment AS assignment
    JOIN app_security.principal AS principal
      ON principal.id = assignment.principal_id
     AND principal.is_active_row
     AND principal.is_human
    WHERE assignment.is_active_row
      AND assignment.source_reference = 'bootstrap:installation_owner'
    ORDER BY assignment.customer_id, assignment.created_at
), inserted_roles AS (
    INSERT INTO app_security.role (
        id, role_name, role_description, created_at, updated_at,
        created_by_id, last_updated_by_id, is_active_row, scope, customer_id,
        role_template_id, is_system_role, is_assignable_in_ux,
        is_mutable_in_ux, role_origin, built_in_role_key
    )
    SELECT gen_random_uuid(), 'Billing Manager',
           'Read-only execution-credit status and usage access for the customer billing owner.',
           now(), now(), owner.principal_id, owner.principal_id, true,
           'CUSTOMER', owner.customer_id, template.id, true, true, false,
           'BUILT_IN', 'BILLING_MANAGER'
    FROM proven_owner AS owner
    CROSS JOIN app_security.role_template AS template
    WHERE template.template_key = 'BILLING_MANAGER'
      AND template.is_active_row
      AND NOT EXISTS (
          SELECT 1
          FROM app_security.role AS existing
          WHERE existing.customer_id = owner.customer_id
            AND existing.built_in_role_key = 'BILLING_MANAGER'
            AND existing.is_active_row
      )
    RETURNING id, customer_id
)
SELECT count(*) FROM inserted_roles;

INSERT INTO app_security.role_capability_mapping (
    id, role_id, customer_id, capability_id, source_secured_item,
    created_at, updated_at, is_active_row
)
SELECT gen_random_uuid(), role_row.id, role_row.customer_id, capability.id,
       capability.capability_name, now(), now(), true
FROM app_security.role AS role_row
CROSS JOIN app_security.capability AS capability
WHERE role_row.built_in_role_key = 'BILLING_MANAGER'
  AND role_row.is_active_row
  AND capability.is_active_row
  AND capability.capability_name IN (
      'event_manager.api.execution_credit_status',
      'event_manager.api.execution_usage_summary'
  )
  AND NOT EXISTS (
      SELECT 1
      FROM app_security.role_capability_mapping AS existing
      WHERE existing.role_id = role_row.id
        AND existing.capability_id = capability.id
        AND existing.is_active_row
  );

INSERT INTO app_security.principal_role_assignment (
    id, principal_id, role_id, customer_id, scope_kind,
    created_at, updated_at, is_active_row, source_reference
)
SELECT gen_random_uuid(), owner.principal_id, role_row.id, owner.customer_id,
       'CUSTOMER', now(), now(), true,
       'migration:issue-36:installation-owner'
FROM (
    SELECT DISTINCT ON (assignment.customer_id)
           assignment.customer_id,
           assignment.principal_id
    FROM app_security.principal_role_assignment AS assignment
    JOIN app_security.principal AS principal
      ON principal.id = assignment.principal_id
     AND principal.is_active_row
     AND principal.is_human
    WHERE assignment.is_active_row
      AND assignment.source_reference = 'bootstrap:installation_owner'
    ORDER BY assignment.customer_id, assignment.created_at
) AS owner
JOIN app_security.role AS role_row
  ON role_row.customer_id = owner.customer_id
 AND role_row.built_in_role_key = 'BILLING_MANAGER'
 AND role_row.is_active_row
WHERE NOT EXISTS (
    SELECT 1
    FROM app_security.principal_role_assignment AS existing
    WHERE existing.role_id = role_row.id
      AND existing.is_active_row
);

COMMIT;
