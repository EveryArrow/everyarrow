BEGIN;

-- A toolbar item executes in the route owned by its parent navigation item.
-- Keep the client signal as an adapter, but make both the route context and
-- executable target explicit in database metadata.
UPDATE console.zone_item toolbar_item
SET route_id = parent_item.route_id,
    metadata = COALESCE(toolbar_item.metadata, '{}'::jsonb)
        || jsonb_build_object(
            'target_kind', CASE
                WHEN toolbar_item.item_kind = 'TOOLBAR_ACTION' THEN 'CAPABILITY_ACTION'
                ELSE 'CLIENT_COMPONENT'
            END,
            'action_target', CASE
                WHEN toolbar_item.item_kind = 'TOOLBAR_ACTION' THEN toolbar_item.capability_key
                ELSE toolbar_item.component_key
            END,
            'handler_key', toolbar_item.signal_key
        ),
    updated_at = now()
FROM console.console_zone toolbar_zone,
     console.zone_item parent_item
WHERE toolbar_item.console_zone_id = toolbar_zone.id
  AND toolbar_zone.zone_kind = 'TOOLBAR'
  AND toolbar_item.parent_zone_item_id = parent_item.id
  AND parent_item.route_id IS NOT NULL
  AND toolbar_item.is_active_row = true
  AND (
        toolbar_item.route_id IS DISTINCT FROM parent_item.route_id
     OR toolbar_item.metadata ->> 'target_kind' IS NULL
     OR toolbar_item.metadata ->> 'action_target' IS NULL
  );

-- Global toolbar components do not navigate, but their registered component
-- target must still be explicit and capability-gated.
UPDATE console.zone_item toolbar_item
SET metadata = COALESCE(toolbar_item.metadata, '{}'::jsonb)
        || jsonb_build_object(
            'target_kind', 'CLIENT_COMPONENT',
            'action_target', toolbar_item.component_key
        ),
    updated_at = now()
FROM console.console_zone toolbar_zone
WHERE toolbar_item.console_zone_id = toolbar_zone.id
  AND toolbar_zone.zone_kind = 'TOOLBAR'
  AND toolbar_item.parent_zone_item_id IS NULL
  AND toolbar_item.component_key IS NOT NULL
  AND toolbar_item.is_active_row = true
  AND (
        toolbar_item.metadata ->> 'target_kind' IS DISTINCT FROM 'CLIENT_COMPONENT'
     OR toolbar_item.metadata ->> 'action_target' IS DISTINCT FROM toolbar_item.component_key
  );

-- Profile/logout is authenticated self-service, not a privileged operation.
-- Keep its capability row for audit/catalog purposes without requiring a role
-- grant merely to reach the account menu.
UPDATE console.zone_item_capability_requirement requirement
SET is_required = false,
    metadata = COALESCE(requirement.metadata, '{}'::jsonb)
        || '{"visibility_policy":"AUTHENTICATED"}'::jsonb,
    updated_at = now()
FROM console.zone_item item
WHERE requirement.zone_item_id = item.id
  AND item.zone_item_key = 'toolbar.global.user-menu'
  AND requirement.is_active_row = true
  AND (
        requirement.is_required IS DISTINCT FROM false
     OR requirement.metadata ->> 'visibility_policy' IS DISTINCT FROM 'AUTHENTICATED'
  );

-- Principal visibility is a row-scope decision in addition to the service-call
-- capability check enforced by Event Manager. The actor comes from the
-- authenticated SecurityContext projection under _security.
CREATE OR REPLACE FUNCTION app_security.principal_select_by_customer_id(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_customer json;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_actor_principal_id uuid := COALESCE(
        NULLIF(params #>> '{_security,principal_id}', '')::uuid,
        NULLIF(params->>'authenticated_principal_id', '')::uuid,
        NULLIF(params->>'principal_id', '')::uuid
    );
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_everyarrow_admin boolean := false;
    v_customer_wide boolean := false;
    v_project_authorized boolean := false;
    v_result json;
BEGIN
    IF v_customer_id IS NULL THEN
        v_customer := app_security.resolve_customer_scope(params);
        v_customer_id := NULLIF(v_customer->>'customer_id', '')::uuid;
    END IF;

    IF v_actor_principal_id IS NULL OR v_customer_id IS NULL THEN
        RETURN '[]'::json;
    END IF;

    SELECT EXISTS (
        SELECT 1
        FROM app_security.active_everyarrow_admin_assignment assignment
        WHERE assignment.principal_id = v_actor_principal_id
    ) INTO v_everyarrow_admin;

    v_customer_wide := COALESCE(app_security.authorize_service_call(json_build_object(
        'service_type', 'security.access_control.principal_select_by_customer_id',
        'secured_item', 'security.access_control.principal_select_by_customer_id',
        'customer_id_hint', v_customer_id,
        'credential', json_build_object('principal_id', v_actor_principal_id)
    ))::jsonb ->> 'authorized', 'false')::boolean;

    IF v_project_id IS NOT NULL THEN
        v_project_authorized := COALESCE(app_security.authorize_service_call(json_build_object(
            'service_type', 'security.access_control.principal_select_by_customer_id',
            'secured_item', 'security.access_control.principal_select_by_customer_id',
            'customer_id_hint', v_customer_id,
            'project_id', v_project_id,
            'credential', json_build_object('principal_id', v_actor_principal_id)
        ))::jsonb ->> 'authorized', 'false')::boolean;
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
        FROM app_security.active_principal principal
        JOIN app_security.principal policy_principal
          ON policy_principal.id = principal.principal_id
        WHERE principal.customer_id = v_customer_id
          AND (
                v_everyarrow_admin
             OR v_customer_wide
             OR principal.principal_id = v_actor_principal_id
             OR (
                    v_project_authorized
                AND v_project_id IS NOT NULL
                AND EXISTS (
                    SELECT 1
                    FROM app_security.principal_role_assignment project_assignment
                    WHERE project_assignment.principal_id = principal.principal_id
                      AND project_assignment.customer_id = v_customer_id
                      AND project_assignment.project_id = v_project_id
                      AND project_assignment.scope_kind = 'PROJECT'
                      AND project_assignment.is_active_row = true
                )
             )
          )
        ORDER BY principal.email, principal.principal_id
    ) principal_row;

    RETURN v_result;
END;
$function$;

COMMENT ON FUNCTION app_security.principal_select_by_customer_id(json) IS
    'Lists principals visible to the authenticated actor: customer-wide admins, selected-project assignments, or self.';

COMMIT;
