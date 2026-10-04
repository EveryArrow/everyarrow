-- EveryArrow/ea-internals#131: installation administration is not platform-root access.
BEGIN;
CREATE OR REPLACE FUNCTION app_security.check_platform_configuration_access(p_params json) RETURNS json
LANGUAGE sql STABLE SECURITY DEFINER SET search_path TO 'app_security', 'pg_catalog'
AS $function$
    SELECT json_build_object('authorized', EXISTS (
        SELECT 1 FROM app_security.active_everyarrow_admin_assignment root_assignment
        WHERE root_assignment.principal_id=NULLIF(p_params->>'principal_id','')::uuid
    ) OR EXISTS (
        SELECT 1
        FROM app_security.active_principal_role owner_assignment
        JOIN app_security.principal actor ON actor.id=owner_assignment.principal_id AND actor.is_active_row
        JOIN app_security.customer installation ON installation.id=owner_assignment.customer_id AND installation.is_active_row
        JOIN app_security.principal installation_identity ON installation_identity.id=installation.principal_id
            AND installation_identity.is_active_row AND installation_identity.principal_type='customer'
            AND installation_identity.source_reference='bootstrap:platform_customer'
        WHERE owner_assignment.principal_id=NULLIF(p_params->>'principal_id','')::uuid
            AND owner_assignment.template_key='INSTALLATION_OWNER'
            AND owner_assignment.built_in_role_key='INSTALLATION_OWNER'
            AND owner_assignment.is_system_role AND owner_assignment.role_origin='BUILT_IN'
            AND owner_assignment.scope_kind='CUSTOMER' AND owner_assignment.role_scope='CUSTOMER'
            AND owner_assignment.assignment_customer_id=owner_assignment.role_customer_id
            AND owner_assignment.customer_id=actor.home_customer_id
            AND owner_assignment.project_id IS NULL AND owner_assignment.console_id IS NULL
            AND owner_assignment.resource_namespace IS NULL
    ));
$function$;
REVOKE ALL ON FUNCTION app_security.check_platform_configuration_access(json) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app_security.check_platform_configuration_access(json) TO ea_runtime;
COMMIT;
