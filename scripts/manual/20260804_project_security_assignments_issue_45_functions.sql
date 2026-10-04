CREATE OR REPLACE FUNCTION app_security.enforce_project_role_assignment_scope() RETURNS trigger
LANGUAGE plpgsql
AS $function$
BEGIN
    IF NEW.scope_kind IS DISTINCT FROM 'PROJECT' THEN
        RETURN NEW;
    END IF;

    IF NEW.project_id IS NULL OR NEW.customer_id IS NULL THEN
        RAISE EXCEPTION 'PROJECT assignments require project_id and customer_id.';
    END IF;
    IF NEW.console_id IS NOT NULL OR NEW.resource_namespace IS NOT NULL THEN
        RAISE EXCEPTION 'PROJECT assignments cannot use console_id or resource_namespace.';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM event_manager.project project_row
        WHERE project_row.id = NEW.project_id
          AND project_row.customer_id = NEW.customer_id
          AND (NOT COALESCE(NEW.is_active_row, false) OR project_row.status = 'ACTIVE')
    ) THEN
        RAISE EXCEPTION 'Active project was not found for assignment customer.';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM app_security.principal principal_row
        WHERE principal_row.id = NEW.principal_id
          AND principal_row.home_customer_id = NEW.customer_id
          AND (NOT COALESCE(NEW.is_active_row, false) OR principal_row.is_active_row)
    ) THEN
        RAISE EXCEPTION 'Active principal was not found for assignment customer.';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM app_security.role role_row
        WHERE role_row.id = NEW.role_id
          AND role_row.customer_id = NEW.customer_id
          AND (NOT COALESCE(NEW.is_active_row, false) OR role_row.is_active_row)
    ) THEN
        RAISE EXCEPTION 'Active role was not found for assignment customer.';
    END IF;

    RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS app_security_project_role_assignment_scope_biu
    ON app_security.principal_role_assignment;
CREATE TRIGGER app_security_project_role_assignment_scope_biu
    BEFORE INSERT OR UPDATE ON app_security.principal_role_assignment
    FOR EACH ROW
    EXECUTE FUNCTION app_security.enforce_project_role_assignment_scope();

CREATE OR REPLACE FUNCTION app_security.project_role_assignment_list(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_include_inactive boolean := COALESCE(NULLIF(params->>'include_inactive', '')::boolean, false);
    v_result json;
BEGIN
    IF v_project_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id and customer_id are required');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Project was not found for customer');
    END IF;

    SELECT COALESCE(json_agg(row_to_json(assignment_row) ORDER BY assignment_row.created_at, assignment_row.assignment_id), '[]'::json)
    INTO v_result
    FROM (
        SELECT assignment.id AS assignment_id,
               assignment.project_id,
               assignment.customer_id,
               assignment.principal_id,
               principal_row.display_name AS principal_display_name,
               principal_row.email AS principal_email,
               assignment.role_id,
               role_row.role_name,
               role_row.built_in_role_key,
               role_template.template_key,
               assignment.scope_kind,
               assignment.created_at,
               assignment.updated_at,
               assignment.created_by_id,
               assignment.last_updated_by_id,
               assignment.is_active_row,
               assignment.source_reference
        FROM app_security.principal_role_assignment assignment
        JOIN app_security.principal principal_row ON principal_row.id = assignment.principal_id
        JOIN app_security.role role_row ON role_row.id = assignment.role_id
        LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
        WHERE assignment.project_id = v_project_id
          AND assignment.customer_id = v_customer_id
          AND assignment.scope_kind = 'PROJECT'
          AND (v_include_inactive OR assignment.is_active_row)
    ) assignment_row;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.project_role_assignment_create(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_assignment_id uuid := COALESCE(NULLIF(p_data->>'assignment_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_principal_id uuid := NULLIF(p_data->>'principal_id', '')::uuid;
    v_role_id uuid := NULLIF(p_data->>'role_id', '')::uuid;
    v_result json;
BEGIN
    IF v_project_id IS NULL OR v_customer_id IS NULL OR v_principal_id IS NULL OR v_role_id IS NULL THEN
        RETURN json_build_object(
            'status', 'error',
            'message', 'project_id, customer_id, principal_id, and role_id are required'
        );
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id
          AND project_row.customer_id = v_customer_id
          AND project_row.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project was not found for customer');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM app_security.principal principal_row
        WHERE principal_row.id = v_principal_id
          AND principal_row.home_customer_id = v_customer_id
          AND principal_row.is_active_row
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active principal was not found for customer');
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM app_security.role role_row
        LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
        WHERE role_row.id = v_role_id
          AND role_row.customer_id = v_customer_id
          AND role_row.is_active_row
          AND COALESCE(role_row.is_assignable_in_ux, true)
          AND COALESCE(role_template.assignable_in_ux, true)
          AND COALESCE(role_template.template_key, '') <> 'EVERYARROW_ADMIN'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Assignable active role was not found for customer');
    END IF;

    INSERT INTO app_security.principal_role_assignment (
        id, principal_id, role_id, customer_id, console_id, project_id,
        scope_kind, resource_namespace, created_at, updated_at,
        created_by_id, last_updated_by_id, is_active_row, source_reference
    ) VALUES (
        v_assignment_id, v_principal_id, v_role_id, v_customer_id, NULL, v_project_id,
        'PROJECT', NULL, now(), now(),
        NULLIF(p_data->>'created_by_id', '')::uuid,
        NULLIF(p_data->>'last_updated_by_id', '')::uuid,
        true, 'security.access_control.project_role_assignment_create'
    )
    RETURNING row_to_json(principal_role_assignment) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN unique_violation THEN
        RETURN json_build_object('status', 'error', 'message', 'Principal already has this active role in the project');
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.project_role_assignment_revoke(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_assignment_id uuid := COALESCE(NULLIF(p_data->>'assignment_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_template_key text;
BEGIN
    IF v_assignment_id IS NULL OR v_project_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'assignment_id, project_id, and customer_id are required');
    END IF;

    SELECT role_template.template_key
    INTO v_template_key
    FROM app_security.principal_role_assignment assignment
    JOIN app_security.role role_row ON role_row.id = assignment.role_id
    LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
    WHERE assignment.id = v_assignment_id
      AND assignment.project_id = v_project_id
      AND assignment.customer_id = v_customer_id
      AND assignment.scope_kind = 'PROJECT'
      AND assignment.is_active_row;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project assignment was not found');
    END IF;
    IF v_template_key = 'EVERYARROW_ADMIN' THEN
        RETURN json_build_object('status', 'error', 'message', 'EveryArrow Admin assignment cannot be changed here');
    END IF;

    UPDATE app_security.principal_role_assignment
    SET is_active_row = false,
        updated_at = now(),
        last_updated_by_id = COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, last_updated_by_id)
    WHERE id = v_assignment_id;

    RETURN json_build_object(
        'status', 'success',
        'assignment_id', v_assignment_id,
        'project_id', v_project_id,
        'revoked', true
    );
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.project_security_projection(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_status text;
    v_result json;
BEGIN
    SELECT project_row.status
    INTO v_project_status
    FROM event_manager.project project_row
    WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'Project was not found for customer');
    END IF;

    SELECT json_build_object(
        'project_id', v_project_id,
        'customer_id', v_customer_id,
        'project_status', v_project_status,
        'assignments', app_security.project_role_assignment_list(json_build_object(
            'project_id', v_project_id,
            'customer_id', v_customer_id,
            'include_inactive', true
        )),
        'principals', COALESCE((
            SELECT json_agg(json_build_object(
                'principal_id', principal_row.id,
                'principal_type', principal_row.principal_type,
                'display_name', principal_row.display_name,
                'email', principal_row.email,
                'job_title', principal_row.job_title,
                'is_human', principal_row.is_human,
                'is_internal', principal_row.is_internal,
                'credentials', COALESCE((
                    SELECT json_agg(json_build_object(
                        'credential_id', credential.id,
                        'credential_type', credential.credential_type,
                        'credential_provider', credential.credential_provider,
                        'name', credential.name,
                        'key_prefix', credential.key_prefix,
                        'created_at', credential.created_at,
                        'updated_at', credential.updated_at,
                        'expires_at', credential.expires_at,
                        'is_active_row', credential.is_active_row
                    ) ORDER BY credential.created_at, credential.id)
                    FROM app_security.principal_credential credential
                    WHERE credential.principal_id = principal_row.id
                ), '[]'::json)
            ) ORDER BY principal_row.display_name, principal_row.id)
            FROM app_security.principal principal_row
            WHERE principal_row.home_customer_id = v_customer_id
              AND principal_row.is_active_row
        ), '[]'::json),
        'roles', COALESCE((
            SELECT json_agg(json_build_object(
                'role_id', role_row.id,
                'role_name', role_row.role_name,
                'role_description', role_row.role_description,
                'role_scope', role_row.scope,
                'role_origin', role_row.role_origin,
                'built_in_role_key', role_row.built_in_role_key,
                'template_key', role_template.template_key,
                'template_display_name', role_template.display_name,
                'assignable', COALESCE(role_row.is_assignable_in_ux, true)
                    AND COALESCE(role_template.assignable_in_ux, true)
                    AND COALESCE(role_template.template_key, '') <> 'EVERYARROW_ADMIN'
            ) ORDER BY role_row.role_name, role_row.id)
            FROM app_security.role role_row
            LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
            WHERE role_row.customer_id = v_customer_id
              AND role_row.is_active_row
        ), '[]'::json)
    ) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.principal_role_assignment_select_by_principal(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'public'
AS $function$
DECLARE
    v_principal json;
    v_principal_id uuid;
    v_result json;
BEGIN
    v_principal := app_security.resolve_principal(params);
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;

    SELECT COALESCE(json_agg(row_to_json(assignment_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT assignment.assignment_id,
               assignment.principal_id,
               assignment.role_id,
               assignment.customer_id,
               assignment.console_id,
               assignment.project_id,
               assignment.scope_kind,
               assignment.resource_namespace,
               assignment.created_at,
               assignment.updated_at,
               assignment.is_active_row,
               assignment.role_name,
               assignment.template_key,
               assignment.template_display_name
        FROM app_security.active_principal_role assignment
        LEFT JOIN event_manager.project project_row ON project_row.id = assignment.project_id
        WHERE assignment.principal_id = v_principal_id
          AND (assignment.scope_kind <> 'PROJECT' OR project_row.status = 'ACTIVE')
        ORDER BY assignment.role_name
    ) assignment_row;

    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.authorize_service_call(p_params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'public'
AS $function$
DECLARE
    v_service_type text := NULLIF(btrim(p_params->>'service_type'), '');
    v_secured_item text := NULLIF(btrim(p_params->>'secured_item'), '');
    v_capability_name text := app_security.runtime_capability_name(
        COALESCE(NULLIF(btrim(p_params->>'secured_item'), ''), NULLIF(btrim(p_params->>'service_type'), ''))
    );
    v_console_id uuid := NULLIF(p_params->>'console_id', '')::uuid;
    v_project_id uuid := NULLIF(p_params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_params->>'customer_id_hint', '')::uuid;
    v_credential json := COALESCE(p_params->'credential', '{}'::json);
    v_principal json;
    v_principal_id uuid;
    v_client_id uuid;
    v_customer_principal_id uuid;
    v_authenticated boolean := false;
    v_authorized boolean := false;
    v_everyarrow_admin boolean := false;
BEGIN
    v_principal := app_security.resolve_principal(json_build_object(
        'principal_id', COALESCE(v_credential->>'principal_id', p_params->>'principal_id'),
        'auth_provider_id', v_credential->>'auth_provider_id',
        'email', v_credential->>'email',
        'key_hash', COALESCE(v_credential->>'key_hash', v_credential->>'hash')
    ));
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_client_id := NULLIF(v_principal->>'client_id', '')::uuid;
    v_customer_id := COALESCE(v_customer_id, NULLIF(v_principal->>'customer_id', '')::uuid);
    v_customer_principal_id := NULLIF(v_principal->>'customer_principal_id', '')::uuid;
    v_authenticated := v_principal_id IS NOT NULL;

    IF v_customer_principal_id IS NULL AND v_customer_id IS NOT NULL THEN
        SELECT customer.principal_id INTO v_customer_principal_id
        FROM app_security.customer customer
        WHERE customer.id = v_customer_id AND customer.is_active_row
        LIMIT 1;
    END IF;

    IF v_authenticated THEN
        SELECT EXISTS (
            SELECT 1 FROM app_security.active_everyarrow_admin_assignment admin_assignment
            WHERE admin_assignment.principal_id = v_principal_id
        ) INTO v_everyarrow_admin;
    END IF;

    IF v_everyarrow_admin THEN
        v_authorized := true;
    ELSIF v_authenticated THEN
        SELECT EXISTS (
            SELECT 1
            FROM app_security.effective_principal_capability grant_row
            LEFT JOIN event_manager.project project_row
              ON project_row.id = grant_row.project_id
             AND project_row.customer_id = grant_row.customer_id
            WHERE grant_row.principal_id = v_principal_id
              AND (
                    (grant_row.scope_kind = 'PROJECT'
                     AND v_project_id IS NOT NULL
                     AND grant_row.project_id = v_project_id
                     AND (v_customer_id IS NULL OR grant_row.customer_id = v_customer_id)
                     AND project_row.status = 'ACTIVE')
                 OR (grant_row.scope_kind <> 'PROJECT'
                     AND (grant_row.scope_kind = 'PLATFORM'
                          OR v_console_id IS NULL
                          OR grant_row.console_id IS NULL
                          OR grant_row.console_id = v_console_id)
                     AND (grant_row.scope_kind IN ('PLATFORM', 'GLOBAL')
                          OR v_customer_id IS NULL
                          OR grant_row.customer_id IS NULL
                          OR grant_row.customer_id = v_customer_id))
                  )
              AND (
                    grant_row.capability_name = v_capability_name
                 OR grant_row.source_secured_item = v_secured_item
                 OR grant_row.capability_name = v_service_type
                 OR grant_row.capability_name = app_security.capability_namespace(v_capability_name) || '.*'
                 OR grant_row.capability_name = 'service.*'
                 OR grant_row.capability_name = 'service_call.*'
                  )
        ) INTO v_authorized;
    END IF;

    RETURN json_build_object(
        'authenticated', v_authenticated,
        'authorized', v_authorized,
        'value', v_authorized,
        'principal_id', v_principal_id,
        'client_id', v_client_id,
        'customer_id', v_customer_id,
        'customer_principal_id', v_customer_principal_id,
        'console_id', v_console_id,
        'project_id', v_project_id,
        'capability_name', v_capability_name,
        'everyarrow_admin', v_everyarrow_admin
    );
END;
$function$;
