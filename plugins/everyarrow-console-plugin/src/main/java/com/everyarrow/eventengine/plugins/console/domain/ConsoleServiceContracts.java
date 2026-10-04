package com.everyarrow.eventengine.plugins.console.domain;

/**
 * Product service contracts used by the console plugin.
 *
 * Kept local so this plugin can compile against older installed Event Manager
 * artifacts while the datamodel cutover branch is in flight.
 */
public final class ConsoleServiceContracts {
    public static final String SECURITY = "security.access_control";
    public static final String CONSOLE = "everyarrow.console";
    public static final String CONNECTOR = "connector";
    public static final String DITTOE_RESOURCE_DISCOVERY = "get_dittoe_resource_discovery";
    public static final String DITTOE_RESOURCE_FIELDS = "get_dittoe_resource_fields";
    public static final String DITTOE_WIZARD_DRAFT_PREVIEW = "preview_dittoe_wizard_draft";
    public static final String DITTOE_SETUP_STATUS = "get_dittoe_setup_status";
    public static final String PIPELINE = "dittoe_swarm.pipeline";
    public static final String REGISTRY = "registry";
    public static final String ENTITLEMENT = "entitlement";
    public static final String GET_CONSOLE = CONSOLE + ".get_console";
    public static final String CONSOLE_SELECT_ONE = CONSOLE + ".console_select_one";
    public static final String PROJECT_SELECT_BY_CUSTOMER_ID = "EveryArrow.event_manager.project_select_by_customer_id";
    public static final String PROJECT_SELECT_ONE = "EveryArrow.event_manager.project_select_one";
    public static final String PROJECT_CREATE = "EveryArrow.event_manager.project_insert";
    public static final String PROJECT_UPDATE = "EveryArrow.event_manager.project_update";
    public static final String PROJECT_ARCHIVE = "EveryArrow.event_manager.project_archive";
    public static final String PROJECT_RESOLVE_DEFAULT =
            "EveryArrow.event_manager.project_resolve_default";
    public static final String PROJECT_CONNECTION_SELECT_BY_PROJECT_ID =
            "EveryArrow.event_manager.project_connection_select_by_project_id";
    public static final String PROJECT_CONNECTION_ASSOCIATE =
            "EveryArrow.event_manager.project_connection_associate";
    public static final String PROJECT_CONNECTION_DISSOCIATE =
            "EveryArrow.event_manager.project_connection_dissociate";
    public static final String PROJECT_CONNECTION_COPY =
            "EveryArrow.event_manager.project_connection_copy";

    public static final String API_KEY_CREATE = SECURITY + ".api_key_create";
    public static final String API_KEY_LIST_BY_PRINCIPAL = SECURITY + ".api_key_list_by_principal";
    public static final String API_KEY_DELETE = SECURITY + ".api_key_delete";
    public static final String APPLICATION_SELECT_ALL = "application_select_all";
    public static final String CUSTOMER_HAS_ONBOARDED = SECURITY + ".customer_has_onboarded";
    public static final String RESOLVE_PRINCIPAL = SECURITY + ".resolve_principal";
    public static final String RESOLVE_CUSTOMER_SCOPE = SECURITY + ".resolve_customer_scope";
    public static final String CUSTOMER_CREATE = SECURITY + ".customer_create";
    public static final String PRINCIPAL_SELECT_BY_CUSTOMER_ID = SECURITY + ".principal_select_by_customer_id";
    public static final String PRINCIPAL_CREATE = SECURITY + ".principal_create";
    public static final String PRINCIPAL_UPDATE = SECURITY + ".principal_update";
    public static final String PRINCIPAL_DELETE = SECURITY + ".principal_delete";
    public static final String ROLE_TEMPLATE_SELECT_ALL = SECURITY + ".role_template_select_all";
    public static final String ROLE_SELECT_BY_CUSTOMER_ID = SECURITY + ".role_select_by_customer_id";
    public static final String ROLE_CREATE = SECURITY + ".role_create";
    public static final String ROLE_UPDATE = SECURITY + ".role_update";
    public static final String ROLE_DELETE = SECURITY + ".role_delete";
    public static final String PRINCIPAL_ROLE_ASSIGNMENT_SELECT_BY_PRINCIPAL =
            SECURITY + ".principal_role_assignment_select_by_principal";
    public static final String PRINCIPAL_ROLE_ASSIGNMENT_INSERT =
            SECURITY + ".principal_role_assignment_insert";
    public static final String PRINCIPAL_ROLE_ASSIGNMENT_DELETE =
            SECURITY + ".principal_role_assignment_delete";
    public static final String PROJECT_ROLE_ASSIGNMENT_LIST =
            SECURITY + ".project_role_assignment_list";
    public static final String PROJECT_ROLE_ASSIGNMENT_CREATE =
            SECURITY + ".project_role_assignment_create";
    public static final String PROJECT_ROLE_ASSIGNMENT_REVOKE =
            SECURITY + ".project_role_assignment_revoke";
    public static final String PROJECT_SECURITY_PROJECTION =
            SECURITY + ".project_security_projection";

    private ConsoleServiceContracts() {
    }
}
