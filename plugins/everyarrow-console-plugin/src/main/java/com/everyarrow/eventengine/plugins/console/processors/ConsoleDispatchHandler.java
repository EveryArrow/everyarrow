package com.everyarrow.eventengine.plugins.console.processors;

import com.everyarrow.dittoe.io.IOServer;
import com.everyarrow.dittoe.io.Reader;
import com.everyarrow.dittoe.io.data.DataStoreInterface;
import com.everyarrow.dittoe.io.data.JavaDataStore;
import com.everyarrow.dittoe.pipelines.behaviors.sourceretrieval.SourceRetrieval;
import com.everyarrow.dittoe.pipelines.behaviors.transformation.Transformation;
import com.everyarrow.dittoe.pipelines.execution.PipelineExecutionStats;
import com.everyarrow.dittoe.utility.metadata.PipelineMetadataUtils;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.plugins.console.domain.ConsoleServiceContracts;
import com.everyarrow.eventengine.plugins.console.domain.ConnectionManifestService;
import com.everyarrow.eventengine.plugins.console.domain.ConsoleRequestScope;
import com.everyarrow.eventengine.plugins.console.domain.DatabaseToDittoeFoundryDemoWorkflow;
import com.everyarrow.eventengine.plugins.console.domain.DittoeDiscoveryException;
import com.everyarrow.eventengine.plugins.console.domain.DittoeResourceDiscoveryService;
import com.everyarrow.eventengine.plugins.console.domain.ModelRegistryService;
import com.everyarrow.eventengine.plugins.console.domain.PostgresHelper;
import com.everyarrow.eventengine.plugins.console.domain.ProjectConnectionService;
import com.everyarrow.eventengine.plugins.console.domain.ServerHelper;
import com.everyarrow.eventengine.plugins.console.domain.SetupOrchestration;
import com.everyarrow.eventengine.plugins.console.domain.TapControllerHelper;
import com.everyarrow.eventengine.plugins.console.domain.WizardDraftPreparationService;
import com.everyarrow.eventengine.plugins.console.domain.logs.PipelineLogPathPolicy;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.google.gson.*;

import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.PipelineMetadata;
import org.everyarrow.dittoe.schema.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static com.everyarrow.utilities.json.JsonUtils.existsAndNotNull;

/**
 * Unified console dispatch handler — replaces both QueryHandler and EventHandler.
 *
 * <h2>Dispatch strategy</h2>
 * <ol>
 *   <li>If the type has <b>custom logic</b> (decrypt, multi-step merge, Dittoe
 *       runtime, orchestration setup, scheduling) → dedicated method.</li>
 *   <li>Otherwise, resolve via {@link #ROUTES} map or fall back through the
 *       unified EveryArrow schema prefixes and call {@code engine.execute()}
 *       directly.</li>
 * </ol>
 *
 * <h2>Cross-cutting</h2>
 * Every call gets: audit-log create → Perch job start → dispatch → Perch job end → audit-log update.
 */
public class ConsoleDispatchHandler extends BaseProcessor implements com.everyarrow.eventengine.core.hooks.ImpersonationOperationHandler {
    @Override
    public String impersonationOperation(ServiceCall call) {
        JsonObject envelope = call.getParams();
        if (envelope == null || !envelope.has("type") || !envelope.get("type").isJsonPrimitive()
                || !envelope.getAsJsonPrimitive("type").isString()) return null;
        String operation = envelope.get("type").getAsString();
        return switch (operation) {
            case "get_console", "get_user_cmd" -> operation;
            case "get_projects", "get_project", "create_project" -> ROUTES.get(operation);
            default -> null;
        };
    }
    private static final Logger logger = LoggerFactory.getLogger(ConsoleDispatchHandler.class);
    private static final String PERCH_JOB_EXECUTION_INSTANCE_ID = "perch.jobExecutionId";
    private static final String CONNECTOR = ConsoleServiceContracts.CONNECTOR + ".";
    private static final String PIPELINE = ConsoleServiceContracts.PIPELINE + ".";
    private static final String PERCH_ROUTE_PREFIX = "perch:";
    private static final String DIRECT_DB_AFTER_AUTH_METADATA = "console.directDbAfterAuth";
    private static final String SECURITY_ACCESS_CONTROL_PREFIX = "security.access_control.";
    private static final String APP_SECURITY_SCHEMA = "app_security";
    private static final boolean MODELS_FEATURE_ENABLED = false;
    private static final Set<String> MODEL_DISPATCH_TYPES = Set.of(
            "get_models",
            "get_model",
            "validate_model_sql",
            "validate_model_ddl",
            "create_model",
            "update_model",
            "delete_model",
            "create_database_to_dittoe_foundry_demo");

    private final PostgresHelper postgresHelper;
    private final ModelRegistryService modelRegistryService;
    private final ProjectConnectionService projectConnectionService;
    private final ConnectionManifestService connectionManifestService;
    private final DittoeResourceDiscoveryService dittoeResourceDiscoveryService;
    private final WizardDraftPreparationService wizardDraftPreparationService;
    private final com.everyarrow.eventengine.core.services.runtime.PostgresHelper runtimePostgresHelper =
            new com.everyarrow.eventengine.core.services.runtime.PostgresHelper();
    private static final String CONSOLIDATED_DB_NAME = "EveryArrow";

    // ── Route table ──────────────────────────────────────────────────────────────
    //  short console name → fully-qualified engine service type.
    //  Anything NOT in this map falls back through the unified EveryArrow schema prefixes.

    private static final Map<String, String> ROUTES;
    static {
        Map<String, String> m = new HashMap<>();

        // Perch SDK calls route through PerchHelper / ServiceCall.execute("perch", ...).
        for (String t : List.of(
                "get_environments",
                "get_groups", "get_group", "get_group_by_name",
                "get_jobs", "get_job", "get_job_by_name",
                "get_tasks", "get_task", "get_task_by_name",
                "get_instrument_executions", "get_instrument_executions_by_parent_id",
                "get_instrument_executions_by_unit_parent_id",
                "get_instrument_unit_executions", "get_instrument_unit_last_executions_by_name",
                "get_all_instrument_unit_application_names",
                "get_all_instrument_unit_system_names",
                "get_fastest_jobs", "get_slowest_jobs",
                "get_fastest_jobs_by_average_duration",
                "get_slowest_jobs_by_average_duration",
                "get_most_executed_jobs", "get_least_executed_jobs",
                "get_jobs_with_most_errors", "get_jobs_success_rate",
                "get_job_executions_count_grouped_by_date",
                "get_job_executions_average_duration_grouped_by_date",
                "get_job_executions_count", "get_latest_job_executions",
                "get_operations_hierarchy",
                "get_jobs_metrics",
                "get_project_runs", "get_project_logs", "get_project_metrics",
                "create_group", "create_group_and_jobs", "update_group", "delete_group",
                "create_job", "update_job", "delete_job",
                "create_task", "update_task", "delete_task",
                "start_group", "end_group", "start_job", "end_job", "start_task", "end_task",
                "add_messages_to_job", "add_messages_to_task",
                "add_statistics_to_job", "add_statistics_to_task",
                "update_instrument_execution_error",
                "merge_job_custom_json_object", "merge_task_custom_json_object")) {
            m.put(t, PERCH_ROUTE_PREFIX + t);
        }
        // App-security service calls.
        m.put("api_key_create", ConsoleServiceContracts.API_KEY_CREATE);
        m.put("api_key_list_by_principal", ConsoleServiceContracts.API_KEY_LIST_BY_PRINCIPAL);
        m.put("api_key_delete", ConsoleServiceContracts.API_KEY_DELETE);
        m.put("application_select_all", ConsoleServiceContracts.APPLICATION_SELECT_ALL);
        m.put("customer_has_onboarded", ConsoleServiceContracts.CUSTOMER_HAS_ONBOARDED);
        m.put("has_customer_onboarded", ConsoleServiceContracts.CUSTOMER_HAS_ONBOARDED);
        m.put("resolve_principal", ConsoleServiceContracts.RESOLVE_PRINCIPAL);
        m.put("resolve_customer_scope", ConsoleServiceContracts.RESOLVE_CUSTOMER_SCOPE);
        m.put("customer_create", ConsoleServiceContracts.CUSTOMER_CREATE);
        m.put("get_principals", ConsoleServiceContracts.PRINCIPAL_SELECT_BY_CUSTOMER_ID);
        m.put("create_principal", ConsoleServiceContracts.PRINCIPAL_CREATE);
        m.put("update_principal", ConsoleServiceContracts.PRINCIPAL_UPDATE);
        m.put("delete_principal", ConsoleServiceContracts.PRINCIPAL_DELETE);

        // Product-neutral platform projects.
        m.put("get_projects", ConsoleServiceContracts.PROJECT_SELECT_BY_CUSTOMER_ID);
        m.put("get_project", ConsoleServiceContracts.PROJECT_SELECT_ONE);
        m.put("create_project", ConsoleServiceContracts.PROJECT_CREATE);
        m.put("update_project", ConsoleServiceContracts.PROJECT_UPDATE);
        m.put("archive_project", ConsoleServiceContracts.PROJECT_ARCHIVE);
        m.put("resolve_default_project", ConsoleServiceContracts.PROJECT_RESOLVE_DEFAULT);
        m.put("get_project_connections", ConsoleServiceContracts.PROJECT_CONNECTION_SELECT_BY_PROJECT_ID);
        m.put("associate_project_connection", ConsoleServiceContracts.PROJECT_CONNECTION_ASSOCIATE);
        m.put("dissociate_project_connection", ConsoleServiceContracts.PROJECT_CONNECTION_DISSOCIATE);
        m.put("copy_project_connection", ConsoleServiceContracts.PROJECT_CONNECTION_COPY);
        m.put("project_connection_copy", ConsoleServiceContracts.PROJECT_CONNECTION_COPY);

        // App-security role management.
        m.put("get_role_templates", ConsoleServiceContracts.ROLE_TEMPLATE_SELECT_ALL);
        m.put("get_roles", ConsoleServiceContracts.ROLE_SELECT_BY_CUSTOMER_ID);
        m.put("create_role", ConsoleServiceContracts.ROLE_CREATE);
        m.put("update_role", ConsoleServiceContracts.ROLE_UPDATE);
        m.put("delete_role", ConsoleServiceContracts.ROLE_DELETE);
        // get_principal_roles is custom-dispatched because it normalizes generated output.
        m.put("get_principal_role_assignments", ConsoleServiceContracts.PRINCIPAL_ROLE_ASSIGNMENT_SELECT_BY_PRINCIPAL);
        m.put("create_principal_role_assignment", ConsoleServiceContracts.PRINCIPAL_ROLE_ASSIGNMENT_INSERT);
        m.put("delete_principal_role_assignment", ConsoleServiceContracts.PRINCIPAL_ROLE_ASSIGNMENT_DELETE);
        m.put("get_project_role_assignments", ConsoleServiceContracts.PROJECT_ROLE_ASSIGNMENT_LIST);
        m.put("create_project_role_assignment", ConsoleServiceContracts.PROJECT_ROLE_ASSIGNMENT_CREATE);
        m.put("revoke_project_role_assignment", ConsoleServiceContracts.PROJECT_ROLE_ASSIGNMENT_REVOKE);
        m.put("get_project_security", ConsoleServiceContracts.PROJECT_SECURITY_PROJECTION);

        // Pipeline compatibility calls that are still emitted by the integrated console UI.
        m.put("claim_runner_attempt", "swarm.runner.claim");
        m.put("get_pipeline_metadata_group", PIPELINE + "get_pipeline_metadata_group");
        m.put("update_pipeline_metadata_dependencies",
                PIPELINE + "update_pipeline_metadata_dependencies");
        m.put("update_pipeline_metadata_group",
                PIPELINE + "pipeline_metadata_group_update");
        m.put("add_pipeline_metadata_mapping",
                PIPELINE + "pipeline_metadata_group_mapping_insert");
        m.put("delete_pipeline_metadata_mapping",
                PIPELINE + "pipeline_metadata_group_mapping_delete");

        ROUTES = Map.copyOf(m);
    }

    // ── Constructor ──────────────────────────────────────────────────────────────

    public ConsoleDispatchHandler(Engine engine) {
        super(engine);
        this.postgresHelper = new PostgresHelper(engine);
        this.modelRegistryService = new ModelRegistryService(engine);
        this.projectConnectionService = new ProjectConnectionService();
        this.connectionManifestService = new ConnectionManifestService();
        this.dittoeResourceDiscoveryService = new DittoeResourceDiscoveryService();
        this.wizardDraftPreparationService = new WizardDraftPreparationService();
    }

    // ── Customer ID resolution ────────────────────────────────────────────────────
    // Cache: auth_provider_id (String) → customer_id (UUID String)
    private static final java.util.concurrent.ConcurrentHashMap<String, String> CUSTOMER_ID_CACHE
            = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Resolves customer_id from bearer principal hints via security.access_control.resolve_principal.
     * Returns null if it cannot be resolved.
     */
    private String resolveCustomerId(ServiceCall parentCall, String authProviderId, String email, String consoleId) {
        // Prefer security-service lookup (matches old CombinedAuthorizer behaviour)
        if ((authProviderId != null && !authProviderId.isBlank())
                || (email != null && !email.isBlank())) {
            String cacheKey = authProviderId != null && !authProviderId.isBlank()
                    ? "auth:" + authProviderId
                    : "email:" + email.toLowerCase(java.util.Locale.ROOT);
            return CUSTOMER_ID_CACHE.computeIfAbsent(cacheKey, key -> {
                try {
                    JsonObject p = new JsonObject();
                    if (authProviderId != null && !authProviderId.isBlank()) {
                        p.addProperty("auth_provider_id", authProviderId);
                    }
                    if (email != null && !email.isBlank()) {
                        p.addProperty("email", email);
                    }
                    JsonObject result = engineExecute(parentCall, ConsoleServiceContracts.RESOLVE_PRINCIPAL, p);
                    String customerId = firstString(result, "customer_id", "value", "id");
                    if (customerId != null) {
                        return customerId;
                    }
                } catch (Exception e) {
                    logger.warn("[dispatch] could not resolve customer_id via security for auth_provider_id={} email={}: {}",
                            authProviderId,
                            email,
                            e.getMessage());
                }
                return null;
            });
        }
        return null;
    }

    // ── Entry point ──────────────────────────────────────────────────────────────

    public JsonElement execute(ServiceCall parentCall) throws Exception {
        return executeDispatch(safeParentCall(parentCall, "console_dispatch"));
    }

    @Override
    public JsonElement execute(JsonObject params, String type, String source) throws Exception {
        return executeDispatch(newServiceCall(params, type, source));
    }

    private JsonElement executeDispatch(ServiceCall parentCall) throws Exception {
        JsonElement directDbResult = directDbResultAfterAuthorization(parentCall);
        if (directDbResult != null) {
            return directDbResult;
        }

        JsonObject params = parentCall.getParams();
        String type = parentCall.getType();
        SecurityContext securityContext = parentCall.getSecurityContext();
        ConsoleRequestScope requestScope = ConsoleRequestScope.from(securityContext);

        // When dispatched via the aggregate "query" / "event" service type the
        // actual operation name lives inside params.type.
        boolean legacyDispatchEnvelope = params != null
                && params.has("type")
                && params.get("type").isJsonPrimitive();
        String innerType = (params != null && params.has("type") && params.get("type").isJsonPrimitive())
                ? params.get("type").getAsString()
                : type;
        requireAllowedDispatchType(innerType, legacyDispatchEnvelope);

        // Extract inner params: REST body is {type, params:{...}} — the DB functions expect
        // only the inner params object, not the full envelope.
        JsonObject innerParams = (params != null && params.has("params") && params.get("params").isJsonObject())
                ? params.getAsJsonObject("params").deepCopy()
                : (params != null ? params.deepCopy() : new JsonObject());

        String dispatchType = canonicalDispatchType(innerType);
        if (securityContext != null && securityContext.getImpersonationSessionId() != null) {
            // Admission and completion are recorded by Security. Do not enter the legacy
            // Console/Perch worker logging path, which would lose the delegated identity.
            if (Set.of("get_console", "get_user_cmd").contains(dispatchType)) {
                ServiceCall scoped = newServiceCall(parentCall, innerParams, dispatchType);
                return wrapSuccess("get_console".equals(dispatchType) ? getConsole(scoped) : getUserCmd(scoped));
            }
            if (Set.of("get_projects", "get_project", "create_project").contains(dispatchType)) {
                innerParams.addProperty("customer_id", securityContext.getCustomerId());
                return wrapSuccess(engineExecuteElement(parentCall, ROUTES.get(dispatchType), innerParams));
            }
            throw new com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException("Unsupported impersonation operation");
        }
        if ("principal_effective_capability_select".equals(dispatchType)) {
            return new com.everyarrow.eventengine.plugins.console.domain.EffectiveCapabilityInspectionService()
                    .list(securityContext, innerParams);
        }
        if ("get_console_zone_creation_options".equals(dispatchType)) {
            return new com.everyarrow.eventengine.plugins.console.domain.ConsoleZoneItemAccessService()
                    .creationOptions(securityContext, innerParams);
        }
        if ("create_console_zone_item".equals(dispatchType)) {
            return new com.everyarrow.eventengine.plugins.console.domain.ConsoleZoneItemAccessService()
                    .create(securityContext, innerParams);
        }
        if (Set.of("get_console_zone_item_access", "update_console_navigation_item", "update_application").contains(dispatchType)) {
            return new com.everyarrow.eventengine.plugins.console.domain.ConsoleZoneItemAccessService()
                    .execute(securityContext, innerParams, !"get_console_zone_item_access".equals(dispatchType));
        }
        if ("get_secured_objects".equals(dispatchType)) {
            return new com.everyarrow.eventengine.plugins.console.domain.SecuredObjectsService(engine)
                    .list(securityContext, innerParams);
        }
        if (Set.of("get_platform_configuration", "save_platform_configuration", "get_platform_configuration_history").contains(dispatchType)) {
            var configuration = new com.everyarrow.eventengine.plugins.console.domain.PlatformConfigurationService();
            return switch (dispatchType) {
                case "save_platform_configuration" -> configuration.save(securityContext, innerParams);
                case "get_platform_configuration_history" -> configuration.history(securityContext);
                default -> configuration.list(securityContext);
            };
        }
        innerParams = "create_principal".equals(dispatchType)
                ? requestScope.applyToAdministrativeTarget(innerParams)
                : requestScope.applyTo(innerParams);

        // Bootstrap-style console calls should remain direct JDBC reads. They do not require
        // customer scope and forcing that resolution can recurse back through this dispatcher
        // before the console shell has even loaded.
        boolean requiresCustomerResolution = !switch (dispatchType) {
            case "get_console", "get_user_cmd", "get_last_visited_url", "update_last_visited_url",
                 "get_applications", "get_console_navigation_items", "application_select_all" -> true;
            default -> false;
        };

        if (requiresCustomerResolution
                && (!innerParams.has("customer_id") || innerParams.get("customer_id").isJsonNull())) {
            String authProviderId = securityContext == null ? null : securityContext.getAuthProviderId();
            String email = securityContext == null ? null : securityContext.getEmail();
            String consoleId = securityContext == null ? null : securityContext.getConsoleId();
            String customerId = resolveCustomerId(parentCall, authProviderId, email, consoleId);
            if (customerId != null) {
                innerParams.addProperty("customer_id", customerId);
            }
        }

        logger.debug("[dispatch] type={} innerType={} dispatchType={} paramKeys={}",
                type, innerType, dispatchType, innerParams.keySet());

        ServiceCall serviceCall = newServiceCall(parentCall, innerParams, dispatchType);

        Exception dispatchFailure = null;
        try {
            postgresHelper.createServiceCall(serviceCall);
            startPerchJob(serviceCall);

            Object data = dispatchCustom(dispatchType, serviceCall);
            if (data == null) {
                // Passthrough is limited to the explicit compatibility route table.
                String fqn = ROUTES.get(dispatchType);
                if (fqn == null) {
                    throw disallowedDispatchType(innerType);
                }
                logger.debug("[dispatch] passthrough fqn={} paramKeys={}",
                        fqn, serviceCall.getParams().keySet());
                JsonElement routedDbResult = fqn.startsWith(PERCH_ROUTE_PREFIX)
                        ? null
                        : executeDbBackedServiceDirect(fqn, serviceCall.getParams());
                if (routedDbResult != null) {
                    data = routedDbResult;
                } else {
                    JsonObject dbResult = fqn.startsWith(PERCH_ROUTE_PREFIX)
                            ? perchHelper().executeObject(
                                    serviceCall,
                                    fqn.substring(PERCH_ROUTE_PREFIX.length()),
                                    serviceCall.getParams())
                            : engineExecute(serviceCall, fqn, serviceCall.getParams());
                    // Universally unwrap {"data": X} wrapper from DB/Perch functions.
                    // The old service returned raw data; the UI expects raw data.
                    if (dbResult.keySet().size() == 1 && dbResult.has("data")) {
                        JsonElement inner = dbResult.get("data");
                        data = (inner != null && !inner.isJsonNull()) ? inner : new JsonArray();
                    } else {
                        data = dbResult;
                    }
                }
                logger.debug("[dispatch] result type={}",
                        data != null ? data.getClass().getSimpleName() : "null");
            }

            return wrapSuccess(data);
        } catch (Exception e) {
            dispatchFailure = e;
            logger.error("Console dispatch error [{}]: {}", innerType, e.getMessage(), e);
            serviceCall.putMetadata("error", e.getMessage());
            return wrapError(e);
        } finally {
            try { endPerchJob(serviceCall, dispatchFailure); } catch (Exception ignored) {}
            postgresHelper.updateServiceCall(serviceCall);
        }
    }

    private void requireAllowedDispatchType(String innerType, boolean legacyDispatchEnvelope) {
        if (innerType == null || innerType.isBlank()) {
            throw disallowedDispatchType(innerType);
        }
        if (legacyDispatchEnvelope && innerType.contains(".")) {
            throw disallowedDispatchType(innerType);
        }
        String dispatchType = canonicalDispatchType(innerType);
        if (!isAllowedDispatchType(dispatchType)) {
            throw disallowedDispatchType(innerType);
        }
    }

    private boolean isAllowedDispatchType(String dispatchType) {
        return (MODELS_FEATURE_ENABLED || !MODEL_DISPATCH_TYPES.contains(dispatchType))
                && (ROUTES.containsKey(dispatchType) || isCustomDispatchType(dispatchType));
    }

    private boolean isCustomDispatchType(String type) {
        return switch (type) {
            case "get_console_zone_creation_options", "create_console_zone_item", "principal_effective_capability_select", "get_console_zone_item_access", "get_secured_objects", "get_platform_configuration", "save_platform_configuration", "get_platform_configuration_history",
                 "get_pipeline_metadata",
                 "get_pipeline_metadatas",
                 "get_pipeline_metadata_groups",
                 "get_pipeline_metadata_group_dag",
                 "get_pipeline_metadata_names",
                 "get_console",
                 "get_last_visited_url",
                 "get_applications",
                 "get_console_navigation_items",
                 "application_select_all",
                 "get_pipeline_errors",
                 "get_pipeline_logs",
                 "get_pipeline_execution_summary",
                 "get_pipeline_execution_details",
                 "get_orchestrations_metrics",
                 "get_pipeline_metadata_group_schedules",
                 "get_dittoe_runner_providers",
                 "get_pipeline_metadata_group",
                 "get_pipeline_group_execution_dag",
                 "get_pipeline_group_instrument_unit_executions",
                 "get_server_resources",
                 "get_resource_fields",
                 ConsoleServiceContracts.DITTOE_RESOURCE_DISCOVERY,
                 ConsoleServiceContracts.DITTOE_RESOURCE_FIELDS,
                 ConsoleServiceContracts.DITTOE_WIZARD_DRAFT_PREVIEW,
                 "preview",
                 ConsoleServiceContracts.DITTOE_SETUP_STATUS,
                 "get_models",
                 "get_model",
                 "validate_model_sql",
                 "validate_model_ddl",
                 "get_customer_servers",
                 "get_supported_servers_with_properties",
                 "get_server_strategies",
                 "get_protected_fields",
                 "get_default_strategy_for_customer_server",
                 "get_principal_roles",
                 "get_foundry_projects",
                 "get_foundry_project",
                 "get_foundry_project_endpoints",
                 "get_foundry_project_endpoint",
                 "get_foundry_project_artifacts",
                 "get_foundry_project_artifact",
                 "get_foundry_postman_collection",
                 "get_foundry_service_registry",
                 "regenerate_foundry_postman",
                 "create_foundry_project",
                 "create_foundry_project_from_order",
                 "delete_foundry_project",
                 "generate_foundry_api",
                 "update_foundry_project_endpoint",
                 "create_pipeline_metadata",
                 "update_pipeline_metadata",
                 "update_last_visited_url",
                 "update_application",
                 "update_console_navigation_item",
                 "create_orchestration",
                 "create_pipeline_metadata_group",
                 "delete_orchestration",
                 "test_connection",
                 "start_pipeline_metadata_group",
                 "schedule_pipeline_metadata_group",
                 "update_pipeline_metadata_group_schedule",
                 "delete_pipeline_metadata_group_schedule",
                 "create_customer_server",
                 "update_customer_server",
                 "delete_customer_server",
                 "copy_project_connection",
                 "project_connection_copy",
                 "validate_connection_manifest",
                 "import_connection_manifest",
                 "create_model",
                 "update_model",
                 "delete_model",
                 "create_database_to_dittoe_foundry_demo",
                 "report_client_operation_failure",
                 "get_user_cmd" -> true;
            default -> false;
        };
    }

    private SecurityAccessDeniedException disallowedDispatchType(String innerType) {
        return new SecurityAccessDeniedException("Console dispatch type is not allowed: " + safeDispatchType(innerType));
    }

    private String safeDispatchType(String innerType) {
        return innerType == null || innerType.isBlank() ? "unknown" : innerType.trim();
    }

    private String canonicalDispatchType(String type) {
        if (type == null || type.isBlank()) {
            return type;
        }
        if (!type.contains(".")) {
            return type;
        }
        int lastDot = type.lastIndexOf('.');
        return lastDot >= 0 && lastDot < type.length() - 1 ? type.substring(lastDot + 1) : type;
    }

    // ── Custom dispatch (returns null if the type is not custom) ──────────────────

    private Object dispatchCustom(String type, ServiceCall sc) throws Exception {
        return switch (type) {
            // ── Query: custom logic ──
            case "get_pipeline_metadata"  -> postgresHelper.getPipelineMetadata(sc);
            case "get_pipeline_metadatas" -> getPipelineMetadatas(sc);
            case "get_pipeline_metadata_groups" -> getPipelineMetadataGroups(sc);
            case "get_pipeline_metadata_group_dag" -> getPipelineMetadataGroupDag(sc);
            case "get_pipeline_metadata_names" -> getPipelineMetadataNames(sc);
            case "get_console"            -> getConsole(sc);
            case "get_last_visited_url"   -> getLastVisitedUrl(sc);
            case "get_applications", "get_console_navigation_items", "application_select_all" ->
                    getConsoleNavigationItems(sc);
            case "update_application", "update_console_navigation_item" ->
                    updateConsoleNavigationItem(sc);
                case "get_pipeline_errors"    -> getPipelineErrors(sc);
                case "get_pipeline_logs"      -> getPipelineLogs(sc);
                case "get_pipeline_execution_summary" -> getPipelineExecutionSummary(sc);
                case "get_pipeline_execution_details" -> getPipelineExecutionDetails(sc);
            case "get_orchestrations_metrics" -> getOrchestrationsMetrics(sc);
            case "get_pipeline_metadata_group_schedules" -> getPipelineMetadataGroupSchedules(sc);
            case "get_dittoe_runner_providers" ->
                    engineExecute(sc, "swarm.runtime.providers", sc.getParams());
            case "get_pipeline_group_execution_dag" ->
                    postgresHelper.getPipelineGroupExecutionDAG(sc, engine);
            case "get_pipeline_group_instrument_unit_executions" ->
                    postgresHelper.getPipelineGroupInstrumentUnitExecutions(sc, engine);
            case "get_server_resources"   -> getServerResources(sc);
            case "get_resource_fields"    -> getResourceFields(sc);
            case ConsoleServiceContracts.DITTOE_RESOURCE_DISCOVERY ->
                    sc.getParams().has("operation_request_id")
                            ? new com.everyarrow.eventengine.plugins.console.domain.WizardDiscoveryOperation().begin(sc.getParams())
                            : dittoeResourceDiscoveryService.discover(sc.getParams());
            case ConsoleServiceContracts.DITTOE_RESOURCE_FIELDS ->
                    dittoeResourceDiscoveryService.fields(sc.getParams());
            case ConsoleServiceContracts.DITTOE_WIZARD_DRAFT_PREVIEW ->
                    sc.getParams().has("operation_request_id")
                            ? new com.everyarrow.eventengine.plugins.console.domain.WizardReviewOperation().begin(sc.getParams())
                            : wizardDraftPreparationService.preview(sc.getParams());
            case ConsoleServiceContracts.DITTOE_SETUP_STATUS -> {
                yield new com.everyarrow.eventengine.plugins.console.domain.WizardOperationRepository().read(
                        sc.getParams().get("customer_id").getAsString(),
                        sc.getParams().get("request_id").getAsString());
            }
            case "preview"                -> preview(sc);
            case "get_models"             -> modelRegistryService.getModels(sc);
            case "get_model"              -> modelRegistryService.getModel(sc);
            case "validate_model_sql", "validate_model_ddl" -> modelRegistryService.validateModelDdl(sc);
            case "report_client_operation_failure" -> reportClientOperationFailure(sc);
            case "get_customer_servers", CONNECTOR + "get_customer_servers" ->
                    getCustomerServers(sc);
            case "get_supported_servers_with_properties", CONNECTOR + "get_supported_servers_with_properties" ->
                    getSupportedServersWithProperties(sc);
            case "get_server_strategies", CONNECTOR + "get_server_strategies" ->
                    getServerStrategies(sc);
            case "get_protected_fields", CONNECTOR + "get_protected_fields" ->
                    getProtectedFields(sc);
            case "get_default_strategy_for_customer_server", CONNECTOR + "get_default_strategy_for_customer_server" ->
                    getDefaultStrategyForCustomerServer(sc);
            case "get_principal_roles"    -> getPrincipalRoles(sc);
            case "get_foundry_projects",
                 "get_foundry_project",
                 "get_foundry_project_endpoints",
                 "get_foundry_project_endpoint",
                 "get_foundry_postman_collection",
                 "get_foundry_service_registry" -> engineExecute(sc, type, sc.getParams());
            case "update_foundry_project_endpoint" -> engineExecute(sc, type, sc.getParams());

            // ── Event: custom logic ──
            case "create_pipeline_metadata"  -> postgresHelper.createPipelineMetadata(sc);
            case "update_pipeline_metadata"  -> postgresHelper.updatePipelineMetadata(sc);
            case "update_last_visited_url"   -> updateLastVisitedUrl(sc);
            case "create_orchestration", "create_pipeline_metadata_group" -> {
                SetupOrchestration orchestration = new SetupOrchestration(engine);
                yield orchestration.createPipelineMetadataGroup(sc);
            }
            case "delete_orchestration" -> deleteOrchestration(sc);
            case "test_connection"      -> testConnection(sc);
            case "start_pipeline_metadata_group", "schedule_pipeline_metadata_group",
                 "update_pipeline_metadata_group_schedule",
                 "delete_pipeline_metadata_group_schedule" -> {
                TapControllerHelper.handleScheduleRequest(sc);
                JsonObject ok = new JsonObject();
                ok.addProperty("success", true);
                yield ok;
            }
            case "create_customer_server", "update_customer_server", "delete_customer_server",
                 CONNECTOR + "create_customer_server", CONNECTOR + "update_customer_server", CONNECTOR + "delete_customer_server" -> {
                if (type.endsWith("create_customer_server") || type.endsWith("update_customer_server")) {
                    ServerHelper.encryptCustomerServer(sc);
                }
                String function = type.substring(type.lastIndexOf('.') + 1);
                JsonElement result = runtimePostgresHelper.processDbFunctionElement(
                        CONSOLIDATED_DB_NAME,
                        "connector",
                        function,
                        sc.getParams());
                if (result.isJsonObject()
                        && result.getAsJsonObject().has("status")
                        && "error".equalsIgnoreCase(
                                result.getAsJsonObject().get("status").getAsString())) {
                    String message = result.getAsJsonObject().has("message")
                            ? result.getAsJsonObject().get("message").getAsString()
                            : "Connection operation failed";
                    throw new ServiceCallHandlerException(message);
                }
                yield result;
            }
            case "copy_project_connection", "project_connection_copy" -> projectConnectionService.copy(sc);
            case "validate_connection_manifest" -> connectionManifestService.validate(sc);
            case "import_connection_manifest" -> connectionManifestService.importManifest(sc);
            case "create_model"           -> modelRegistryService.createModel(sc);
            case "update_model"           -> modelRegistryService.updateModel(sc);
            case "delete_model"           -> modelRegistryService.deleteModel(sc);
            case "create_database_to_dittoe_foundry_demo" -> runDatabaseToDittoeFoundryDemo(sc);
            case "regenerate_foundry_postman",
                 "create_foundry_project",
                 "create_foundry_project_from_order",
                 "delete_foundry_project",
                 "generate_foundry_api" -> engineExecute(sc, type, sc.getParams());

            // get_user_cmd: cu.cmd may be a bare array, {"data":[...]}, or
            // a ConsoleDetailsModel object {"console":{...},"zones":[...]}.
            // Always return ConsoleZoneModel[] so the UI can call .flatMap().
            case "get_user_cmd" -> getUserCmd(sc);

            default -> null;   // not custom — caller uses route table
        };
    }

    // ── Engine helpers ───────────────────────────────────────────────────────────

    private JsonObject runDatabaseToDittoeFoundryDemo(ServiceCall serviceCall) {
        DatabaseToDittoeFoundryDemoWorkflow.Operations operations =
                new DatabaseToDittoeFoundryDemoWorkflow.Operations() {
            @Override
            public JsonObject foundryEvent(ServiceCall parentCall, String type, JsonObject params) throws Exception {
                return engineExecute(
                        parentCall,
                        "foundry_event_dispatch",
                        foundryDispatchEnvelope(type, params));
            }

            @Override
            public JsonObject foundryQuery(ServiceCall parentCall, String type, JsonObject params) throws Exception {
                return engineExecute(
                        parentCall,
                        "foundry_query_dispatch",
                        foundryDispatchEnvelope(type, params));
            }

            @Override
            public JsonObject validateModel(ServiceCall parentCall, JsonObject params) {
                return modelRegistryService.validateModelDdl(
                        newServiceCall(parentCall, params, "validate_model_ddl"));
            }

            @Override
            public JsonObject createModel(ServiceCall parentCall, JsonObject params) throws Exception {
                return modelRegistryService.createModel(
                        newServiceCall(parentCall, params, "create_model"));
            }

            @Override
            public JsonObject createOrchestration(ServiceCall parentCall, JsonObject params) throws Exception {
                return new SetupOrchestration(engine).createPipelineMetadataGroupSync(
                        newServiceCall(parentCall, params, "create_pipeline_metadata_group"));
            }
        };
        return new DatabaseToDittoeFoundryDemoWorkflow(operations).run(serviceCall);
    }

    private JsonObject foundryDispatchEnvelope(String type, JsonObject params) {
        JsonObject envelope = new JsonObject();
        envelope.addProperty("type", type);
        envelope.add("params", params == null ? new JsonObject() : params);
        return envelope;
    }

    private JsonElement engineExecuteElement(String serviceType, JsonObject params) throws Exception {
        return engineExecuteElement(null, serviceType, params);
    }

    private JsonElement engineExecuteElement(ServiceCall parentCall, String serviceType, JsonObject params) throws Exception {
        if (parentCall != null) {
            ServiceCall call = newServiceCall(parentCall, params, serviceType);
            call.putMetadata(DIRECT_DB_AFTER_AUTH_METADATA, true);
            ServiceCallResponse response = engine.execute(call);
            if (parentCall.getSecurityContext() != null
                    && parentCall.getSecurityContext().getImpersonationSessionId() != null
                    && !response.isSuccessful()) {
                if (response.getFailure() != null && response.getFailure().getCause() instanceof Exception failure) {
                    throw failure;
                }
                throw new IllegalStateException("Delegated operation failed");
            }
            return response.getBody() != null ? response.getBody() : new JsonObject();
        }

        JsonElement directDbResult = executeDbBackedServiceDirect(serviceType, params);
        if (directDbResult != null) {
            return directDbResult;
        }

        ServiceCall call = newServiceCall(params, serviceType, "console");
        ServiceCallResponse response = engine.execute(call);
        return response.getBody() != null ? response.getBody() : new JsonObject();
    }

    private JsonObject engineExecute(String serviceType, JsonObject params) throws Exception {
        JsonElement result = engineExecuteElement(serviceType, params);
        return result != null && result.isJsonObject() ? result.getAsJsonObject() : new JsonObject();
    }

    private JsonObject engineExecute(ServiceCall parentCall, String serviceType, JsonObject params) throws Exception {
        JsonElement result = engineExecuteElement(parentCall, serviceType, params);
        return result != null && result.isJsonObject() ? result.getAsJsonObject() : new JsonObject();
    }

    private JsonElement directDbResultAfterAuthorization(ServiceCall parentCall) {
        if (parentCall == null || !Boolean.TRUE.equals(parentCall.getMetadata(DIRECT_DB_AFTER_AUTH_METADATA))) {
            return null;
        }
        return executeDbBackedServiceDirect(parentCall.getType(), parentCall.getParams());
    }

    /**
     * Internal console helper calls should not re-enter the engine pipeline for
     * DB-backed services. Doing so can recurse into this dispatcher again when a
     * serviceType is also part of the console namespace. If the registry says a
     * service is DB-backed, execute the function directly and preserve the same
     * JSON contract GenericProcessHandler would return.
     */
    private JsonElement executeDbBackedServiceDirect(String serviceType, JsonObject params) {
        if (serviceType == null || serviceType.isBlank()) {
            return null;
        }

        String normalizedServiceType = normalizeConsolidatedServiceType(serviceType);
        if (ConsoleServiceContracts.API_KEY_CREATE.equals(normalizedServiceType)) {
            // SecurityApiKeyService must generate the secret in-process. The legacy SQL
            // function accepts pre-hashed material and can never return a one-time raw key.
            return null;
        }

        var def = engine.getRegistry().getDefinition(normalizedServiceType);
        if (def == null) {
            def = engine.getPluginManager().getDefinition(normalizedServiceType).orElse(null);
        }
        if (def == null) {
            def = engine.getRegistry().getDefinition(serviceType);
        }
        if (def == null) {
            def = engine.getPluginManager().getDefinition(serviceType).orElse(null);
        }
        String database = null;
        String schema = null;
        String function = null;
        String jsonType = "json";
        if (def != null) {
            if (def.getJsonType() != null && !def.getJsonType().isBlank()) {
                jsonType = def.getJsonType();
            }
            database = firstNonBlank(def.getDbDatabase(), database);
            schema = firstNonBlank(def.getDbSchema(), schema);
            function = firstNonBlank(def.getDbFunction(), function);
            if (def.getSource() != null && def.getSource().startsWith("db:")) {
                database = firstNonBlank(database, def.getSource().substring(3));
            }
        }

        if (database == null && !looksLikeConsolidatedDbService(normalizedServiceType)) {
            return null;
        }

        if (schema == null || function == null) {
            if (normalizedServiceType.startsWith(SECURITY_ACCESS_CONTROL_PREFIX)) {
                schema = APP_SECURITY_SCHEMA;
                function = normalizedServiceType.substring(SECURITY_ACCESS_CONTROL_PREFIX.length());
            } else {
                String[] parts = normalizedServiceType.split("\\.");
                if (parts.length < 2) {
                    return null;
                }

                if (parts.length == 2) {
                    schema = parts[0];
                    function = parts[1];
                } else {
                    schema = parts[parts.length - 2];
                    function = parts[parts.length - 1];
                }
            }
        }

        if (database == null) {
            database = CONSOLIDATED_DB_NAME;
        }
        return runtimePostgresHelper.processDbFunctionElement(database, schema, function, jsonType,
                params != null ? params : new JsonObject());
    }

    private String normalizeConsolidatedServiceType(String serviceType) {
        if (serviceType == null || serviceType.isBlank()) {
            return serviceType;
        }
        if (serviceType.startsWith("EveryArrow.")) {
            return serviceType;
        }
        if (serviceType.startsWith("dittoe_swarm.pipeline.")) {
            return serviceType;
        }
        if (serviceType.startsWith("everyarrow.")) {
            return "EveryArrow." + serviceType.substring("everyarrow.".length());
        }
        if (serviceType.startsWith("connector.")) {
            return "EveryArrow.connector." + serviceType.substring("connector.".length());
        }
        if (serviceType.startsWith("console.")) {
            return "EveryArrow.console." + serviceType.substring("console.".length());
        }
        if (serviceType.startsWith("pipeline.")) {
            return "dittoe_swarm.pipeline." + serviceType.substring("pipeline.".length());
        }
        return serviceType;
    }

    private boolean looksLikeConsolidatedDbService(String serviceType) {
        if (serviceType == null || serviceType.isBlank()) {
            return false;
        }
        if ("console_event_dispatch".equals(serviceType) || "console_query_dispatch".equals(serviceType)) {
            return false;
        }
        return serviceType.startsWith("EveryArrow.")
                || serviceType.startsWith("everyarrow.")
                || serviceType.startsWith("security.access_control.")
                || serviceType.startsWith("app_security.")
                || serviceType.startsWith("connector.")
                || serviceType.startsWith("pipeline.")
                || serviceType.startsWith("registry.")
                || serviceType.startsWith("dittoe_swarm.")
                || serviceType.startsWith("ea_security.");
    }

    private String firstNonBlank(String primary, String fallback) {
        return primary == null || primary.isBlank() ? fallback : primary;
    }

    private void startPerchJob(ServiceCall serviceCall) {
        if (shouldSkipConsolePerchTracking(serviceCall.getType())) {
            return;
        }
        try {
            String executionId = perchHelper().startStandaloneJob(
                    serviceCall,
                    serviceCall.getType(),
                    "everyarrow-console",
                    "console",
                    "Console dispatch " + serviceCall.getType());
                serviceCall.putMetadata(PERCH_JOB_EXECUTION_INSTANCE_ID, executionId);
        } catch (Exception e) {
            logger.debug("Perch startJob skipped: {}", e.getMessage());
        }
    }

    private void endPerchJob(ServiceCall serviceCall, Exception failure) {
        if (shouldSkipConsolePerchTracking(serviceCall.getType())) {
            return;
        }
        try {
            Object executionId = serviceCall.getMetadata(PERCH_JOB_EXECUTION_INSTANCE_ID);
            if (executionId == null || executionId.toString().isBlank()) {
                return;
            }
            perchHelper().endJob(serviceCall, executionId.toString(), failure);
        } catch (Exception e) {
            logger.debug("Perch endJob skipped: {}", e.getMessage());
        }
    }

    private Object reportClientOperationFailure(ServiceCall serviceCall) {
        JsonObject params = serviceCall.getParams();
        String operation = requiredDiagnosticText(params, "operation", 120);
        String stage = requiredDiagnosticText(params, "stage", 120);
        String correlationId = requiredDiagnosticText(params, "correlation_id", 120);
        String message = requiredDiagnosticText(params, "message", 1000);
        throw new IllegalStateException(
                "Client operation failed [" + operation + "/" + stage + ", correlation="
                        + correlationId + "]: " + message);
    }

    private String requiredDiagnosticText(JsonObject params, String key, int maximumLength) {
        if (params == null || !params.has(key) || params.get(key).isJsonNull()) {
            throw new IllegalArgumentException(key + " is required");
        }
        String value = params.get(key).getAsString().trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value.length() <= maximumLength ? value : value.substring(0, maximumLength);
    }

    private boolean isBootstrapConsoleCall(String serviceType) {
        String dispatchType = canonicalDispatchType(serviceType);
        return switch (dispatchType) {
            case "get_console", "get_user_cmd", "get_last_visited_url", "update_last_visited_url",
                 "get_applications", "get_console_navigation_items" -> true;
            default -> false;
        };
    }

    private boolean shouldSkipConsolePerchTracking(String serviceType) {
        String dispatchType = canonicalDispatchType(serviceType);
        if (isBootstrapConsoleCall(dispatchType)) {
            return true;
        }
        return switch (dispatchType) {
            case "get_foundry_projects",
                 "get_foundry_project",
                 "get_foundry_project_endpoints",
                 "get_foundry_project_endpoint",
                 "get_foundry_postman_collection",
                 "get_foundry_service_registry",
                 "regenerate_foundry_postman",
                 "create_foundry_project",
                 "delete_foundry_project",
                 "generate_foundry_api",
                 "update_foundry_project_endpoint",
                 "test_connection",
                 "get_supported_servers_with_properties",
                 "get_customer_servers",
                 "get_server_resources",
                 "get_server_strategies",
                 "get_resource_fields",
                 ConsoleServiceContracts.DITTOE_RESOURCE_DISCOVERY,
                 ConsoleServiceContracts.DITTOE_RESOURCE_FIELDS,
                 ConsoleServiceContracts.DITTOE_WIZARD_DRAFT_PREVIEW,
                 "create_customer_server",
                 ConsoleServiceContracts.DITTOE_SETUP_STATUS,
                 "update_customer_server",
                 "delete_customer_server",
                 "api_keys_get_all_for_user",
                 "api_keys_insert",
                 "api_keys_delete",
                 "application_select_all",
                 "has_customer_onboarded",
                 "api_key_list_by_principal",
                 "api_key_create",
                 "api_key_delete",
                 "customer_has_onboarded" -> true;
            default -> false;
        };
    }

    // ── Response wrapping ────────────────────────────────────────────────────────

    /**
     * Returns data exactly as-is. The old console service returned raw DB results;
     * the UI expects raw data without any success/message wrapper.
     */
    private static JsonElement wrapSuccess(Object data) {
        if (data instanceof JsonElement je) return je;
        if (data instanceof String s) {
            try { return JsonParser.parseString(s); }
            catch (Exception e) {
                JsonObject fb = new JsonObject();
                fb.addProperty("data", s);
                return fb;
            }
        }
        return new JsonObject();
    }

    private static JsonObject wrapError(Exception e) {
        JsonObject err = new JsonObject();
        err.addProperty("success", false);
        if (e instanceof DittoeDiscoveryException discoveryError) {
            err.addProperty("error_code", discoveryError.code());
            err.addProperty("message", discoveryError.getMessage());
        } else if (e instanceof ConnectionTestException connectionError) {
            err.addProperty("error_code", connectionError.code);
            err.addProperty("message", connectionError.getMessage());
        } else {
            err.addProperty("message", "Error in EveryArrow Console Service Layer: " + e.getMessage());
        }
        err.addProperty("error", e.getMessage());
        return err;
    }

    // ══════════════════════════════════════════════════════════════════════════════
    // Custom method implementations  (moved from QueryHandler / EventHandler)
    // ══════════════════════════════════════════════════════════════════════════════
    // get_principal_roles: returns role_id[] for a given principal.
    private JsonArray getPrincipalRoles(ServiceCall sc) throws Exception {
        JsonObject params = sc.getParams();
        String principalId = firstString(params, "principal_id", "id");
        if (principalId == null || principalId.isBlank()) return new JsonArray();

        JsonObject lookupParams = new JsonObject();
        lookupParams.addProperty("principal_id", principalId);
        if (params.has("customer_id") && !params.get("customer_id").isJsonNull()) {
            lookupParams.add("customer_id", params.get("customer_id"));
        }
        JsonElement result = engineExecuteElement(sc,
                ConsoleServiceContracts.PRINCIPAL_ROLE_ASSIGNMENT_SELECT_BY_PRINCIPAL, lookupParams);
        JsonArray roleRecords = extractDataArray(result);

        java.util.Set<String> seenRoleIds = new java.util.LinkedHashSet<>();
        for (var el : roleRecords) {
            if (el.isJsonObject() && el.getAsJsonObject().has("role_id")
                    && (!el.getAsJsonObject().has("is_active_row")
                    || el.getAsJsonObject().get("is_active_row").getAsBoolean())) {
                seenRoleIds.add(el.getAsJsonObject().get("role_id").getAsString());
            }
        }

        JsonArray roleIds = new JsonArray();
        seenRoleIds.forEach(roleIds::add);
        return roleIds;
    }

    /** Unwrap {"data": [...]} or single-object {"data": {...}} into a JsonArray. */
    private static JsonArray extractDataArray(JsonElement result) {
        if (result == null || result.isJsonNull()) return new JsonArray();
        if (result.isJsonArray()) return result.getAsJsonArray();
        if (!result.isJsonObject()) return new JsonArray();

        JsonObject object = result.getAsJsonObject();
        if (object.has("data") && object.get("data").isJsonArray()) {
            return object.getAsJsonArray("data");
        }
        if (object.has("data") && object.get("data").isJsonObject()) {
            JsonArray a = new JsonArray();
            a.add(object.get("data"));
            return a;
        }
        return new JsonArray();
    }

    // ── get_user_cmd: normalize to ConsoleZoneModel[] regardless of cu.cmd shape ───

    private static String firstString(JsonObject object, String... keys) {
        if (object == null || keys == null) return null;
        for (String key : keys) {
            if (object.has(key) && !object.get(key).isJsonNull()) {
                return object.get(key).getAsString();
            }
        }
        if (object.has("data") && object.get("data").isJsonObject()) {
            return firstString(object.getAsJsonObject("data"), keys);
        }
        return null;
    }

    private static String requiredProjectId(JsonObject params) {
        String projectId = firstString(params, "project_id");
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter: project_id");
        }
        return projectId;
    }

    private JsonObject getConsoleById(JsonObject params) throws Exception {
        JsonObject lookupParams = params != null ? params.deepCopy() : new JsonObject();
        if (lookupParams.has("console_id") && !lookupParams.has("id")) {
            lookupParams.add("id", lookupParams.get("console_id"));
        }
        JsonObject result = engineExecute(ConsoleServiceContracts.CONSOLE_SELECT_ONE, lookupParams);
        if (result != null && result.has("data") && result.get("data").isJsonObject()) {
            return result.getAsJsonObject("data");
        }
        return result != null ? result : new JsonObject();
    }

    private JsonObject getConsole(ServiceCall sc) throws Exception {
        return buildConsoleBootstrap(sc);
    }

    private JsonObject getPipelineExecutionDetails(ServiceCall sc) throws Exception {
        JsonElement parsed = JsonParser.parseString(
                postgresHelper.getPipelineGroupExecutionDAG(sc, engine));
        JsonArray nodes = parsed.isJsonArray() ? parsed.getAsJsonArray() : new JsonArray();
        JsonObject counts = new JsonObject();
        java.util.List<String> statuses = new java.util.ArrayList<>();

        for (JsonElement element : nodes) {
            if (!element.isJsonObject()) continue;
            JsonObject node = element.getAsJsonObject();
            JsonObject data = node.has("data") && node.get("data").isJsonObject()
                    ? node.getAsJsonObject("data") : node;
            String status = normalizeExecutionStatus(firstString(data, "status", "pipelineStatus"));
            data.addProperty("status", status);
            statuses.add(status);
            counts.addProperty(status, counts.has(status) ? counts.get(status).getAsInt() + 1 : 1);
        }

        JsonObject result = new JsonObject();
        result.addProperty("groupExecutionId", firstString(sc.getParams(), "executionId", "group_execution_id"));
        result.addProperty("groupStatus", deriveExecutionGroupStatus(statuses));
        result.add("counts", counts);
        result.add("nodes", nodes);
        result.addProperty("retrievedAt", java.time.Instant.now().toString());
        result.addProperty("authoritative", true);
        return result;
    }

    static String normalizeExecutionStatus(String value) {
        if (value == null || value.isBlank()) return "PENDING";
        return switch (value.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "WAITING" -> "PROVISIONING";
            case "IN_PROGRESS", "HEARTBEAT" -> "RUNNING";
            case "SUCCESS", "COMPLETED" -> "SUCCESSFUL";
            case "ERROR" -> "FAILED";
            default -> value.trim().toUpperCase(java.util.Locale.ROOT);
        };
    }

    static String deriveExecutionGroupStatus(java.util.List<String> statuses) {
        if (statuses.isEmpty()) return "PENDING";
        if (statuses.contains("RUNNING")) return "RUNNING";
        if (statuses.contains("PROVISIONING")) return "PROVISIONING";
        if (statuses.contains("QUEUED")) return "QUEUED";
        if (statuses.contains("PENDING")) return "PENDING";
        boolean successful = statuses.contains("SUCCESSFUL");
        boolean unsuccessful = statuses.stream().anyMatch(
                status -> java.util.Set.of("FAILED", "TIMED_OUT", "CANCELLED", "COMPLETED_WITH_ERRORS").contains(status));
        if (successful && unsuccessful) return "COMPLETED_WITH_ERRORS";
        if (statuses.contains("FAILED")) return "FAILED";
        if (statuses.contains("TIMED_OUT")) return "TIMED_OUT";
        if (statuses.contains("CANCELLED")) return "CANCELLED";
        if (statuses.contains("COMPLETED_WITH_ERRORS")) return "COMPLETED_WITH_ERRORS";
        return "SUCCESSFUL";
    }

    private JsonArray getUserCmd(ServiceCall sc) throws Exception {
        JsonObject result = buildConsoleBootstrap(sc);
        if (result.has("zones") && result.get("zones").isJsonArray()) {
            return result.getAsJsonArray("zones");
        }
        if (result.has("cmd") && result.get("cmd").isJsonObject()) {
            JsonObject cmd = result.getAsJsonObject("cmd");
            if (cmd.has("zones") && cmd.get("zones").isJsonArray()) {
                return cmd.getAsJsonArray("zones");
            }
        }
        logger.warn("[get_user_cmd] console bootstrap did not contain zones");
        return new JsonArray();
    }

    private JsonObject getLastVisitedUrl(ServiceCall sc) {
        JsonObject result = new JsonObject();
        result.add("last_visited_url", JsonNull.INSTANCE);
        return result;
    }

    private JsonObject updateLastVisitedUrl(ServiceCall sc) {
        JsonObject result = new JsonObject();
        result.addProperty("success", true);
        return result;
    }

    private JsonArray getConsoleNavigationItems(ServiceCall sc) throws SQLException {
        String consoleId = resolveConsoleId(sc.getParams());
        if (consoleId == null || consoleId.isBlank()) {
            return new JsonArray();
        }

        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM platform_runtime.console_navigation_items(?::text)")) {
            ps.setString(1, consoleId);
            return parseJsonArrayResult(ps);
        }
    }

    private JsonObject updateConsoleNavigationItem(ServiceCall sc) throws SQLException {
        return new com.everyarrow.eventengine.plugins.console.domain.ConsoleZoneItemAccessService()
                .execute(sc.getSecurityContext(), sc.getParams(), true);
    }
    private static String requiredUuid(JsonObject params, String fieldName) {
        String value = requiredString(params, fieldName);
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(fieldName + " must be a UUID", exception);
        }
    }

    private static String requiredString(JsonObject params, String fieldName) {
        String value = nullableString(params, fieldName);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    private static String nullableString(JsonObject params, String fieldName) {
        if (params == null || !params.has(fieldName) || params.get(fieldName).isJsonNull()) {
            return null;
        }
        if (!params.get(fieldName).isJsonPrimitive()) {
            throw new IllegalArgumentException(fieldName + " must be text");
        }
        return params.get(fieldName).getAsString();
    }

    private static int requiredNonNegativeInteger(JsonObject params, String fieldName) {
        if (params == null || !params.has(fieldName) || params.get(fieldName).isJsonNull()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        try {
            int value = new BigDecimal(params.get(fieldName).getAsString()).intValueExact();
            if (value < 0) {
                throw new IllegalArgumentException(fieldName + " must be zero or greater");
            }
            return value;
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IllegalArgumentException(fieldName + " must be an integer", exception);
        }
    }

    private JsonObject buildConsoleBootstrap(ServiceCall serviceCall) throws SQLException {
        JsonObject params = serviceCall.getParams();
        String consoleId = resolveConsoleId(params);
        if (consoleId == null || consoleId.isBlank()) {
            throw new IllegalArgumentException("Missing console identifier");
        }

        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection()) {
            JsonObject console = loadConsoleRecord(conn, consoleId);
            String principalId = serviceCall.getSecurityContext() == null
                    ? null : serviceCall.getSecurityContext().getPrincipalId();
            String customerId = serviceCall.getSecurityContext() == null
                    ? null : serviceCall.getSecurityContext().getCustomerId();
            String projectId = firstString(params, "project_id", "projectId");
            JsonArray zones = loadConsoleZones(conn, consoleId, console, principalId, customerId, projectId);

            JsonObject cmd = new JsonObject();
            cmd.add("console", console);
            cmd.add("zones", zones);
            JsonObject authorizationAudit = summarizeAuthorizationAudit(zones, principalId);
            cmd.add("authorization_audit", authorizationAudit.deepCopy());

            JsonObject result = console.deepCopy();
            result.add("console", console);
            result.add("zones", zones);
            result.add("cmd", cmd);
            result.add("console_metadata", cmd.deepCopy());
            result.addProperty("console_id", console.get("id").getAsString());
            result.add("authorization_audit", authorizationAudit);
            return result;
        }
    }

    static JsonObject summarizeAuthorizationAudit(JsonArray zones, String principalId) {
        int total = 0;
        int allowed = 0;
        int denied = 0;
        JsonArray deniedItems = new JsonArray();
        for (JsonElement zoneElement : zones) {
            if (!zoneElement.isJsonObject()) continue;
            JsonArray items = zoneElement.getAsJsonObject().getAsJsonArray("console_zone_objects");
            if (items == null) continue;
            for (JsonElement itemElement : items) {
                if (!itemElement.isJsonObject()) continue;
                JsonObject item = itemElement.getAsJsonObject();
                JsonObject audit = item.has("authorization_audit") && item.get("authorization_audit").isJsonObject()
                        ? item.getAsJsonObject("authorization_audit") : null;
                if (audit == null) continue;
                total++;
                if (audit.has("allowed") && audit.get("allowed").getAsBoolean()) {
                    allowed++;
                } else {
                    denied++;
                    if (item.has("id")) deniedItems.add(item.get("id"));
                }
            }
        }

        JsonObject audit = new JsonObject();
        audit.addProperty("mode", "enforced");
        audit.addProperty("enforced", true);
        audit.addProperty("principal_resolved", principalId != null && !principalId.isBlank());
        audit.addProperty("total_items", total);
        audit.addProperty("allowed_items", allowed);
        audit.addProperty("denied_items", denied);
        audit.add("denied_item_ids", deniedItems);
        return audit;
    }

    private JsonObject loadConsoleRecord(Connection conn, String consoleId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM platform_runtime.console_record(?::text)")) {
            ps.setString(1, consoleId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getString(1) == null) {
                    throw new IllegalArgumentException("Console not found for id: " + consoleId);
                }
                JsonElement parsed = JsonParser.parseString(rs.getString(1));
                return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
            }
        }
    }

    private JsonArray loadConsoleZones(
            Connection conn,
            String consoleId,
            JsonObject console,
            String principalId,
            String customerId,
            String projectId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM platform_runtime.console_zones(?::text,?::text,?::text,?::text,?::text,?::text)")) {
            ps.setString(1, principalId);
            ps.setString(2, customerId);
            ps.setString(3, projectId);
            ps.setString(4, consoleId);
            ps.setString(5, console.get("console_uuid").getAsString());
            ps.setString(6, consoleId);
            return parseJsonArrayResult(ps);
        }
    }

    private String resolveConsoleId(JsonObject params) throws SQLException {
        String directId = firstString(params, "console_id", "id");
        String slug = firstString(params, "slug");
        if (slug != null && !slug.isBlank()) {
            try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT * FROM platform_runtime.console_by_slug(?::text)")) {
                ps.setString(1, slug);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String resolvedId = rs.getString(1);
                        if (directId != null
                                && !directId.isBlank()
                                && !"NaN".equalsIgnoreCase(directId)
                                && !directId.equals(resolvedId)) {
                            logger.warn("[get_console] slug {} resolved to {} but request also carried stale console_id {}. Preferring slug resolution.",
                                    slug, resolvedId, directId);
                        }
                        return resolvedId;
                    }
                }
            }
        }

        if (directId != null && !directId.isBlank() && !"NaN".equalsIgnoreCase(directId)) {
            if (consoleExists(directId)) {
                return directId;
            }
            String fallbackId = defaultConsoleId();
            if (fallbackId != null && !fallbackId.isBlank()) {
                logger.warn("[get_console] request carried stale console_id {}. Falling back to default console {}.",
                        directId, fallbackId);
                return fallbackId;
            }
            return directId;
        }

        return defaultConsoleId();
    }

    private boolean consoleExists(String consoleId) throws SQLException {
        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM platform_runtime.console_exists(?::text)")) {
            ps.setString(1, consoleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.warn("[get_console] could not validate console_id {}: {}", consoleId, e.getMessage());
            return false;
        }
    }

    private String defaultConsoleId() throws SQLException {
        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM platform_runtime.console_default()");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return rs.getString(1);
            }
        }

        return null;
    }

    // ── get_customer_servers: DB + decrypt ────────────────────────────────────────

    private Object getCustomerServers(ServiceCall sc) throws Exception {
        JsonArray servers = queryCustomerServers(sc);
        for (JsonElement el : servers) {
            ServerHelper.decryptCustomerServer(el.getAsJsonObject());
        }
        return servers;
    }

    private JsonArray getSupportedServersWithProperties(ServiceCall sc) throws SQLException {
        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT COALESCE(
                         jsonb_agg(
                             jsonb_build_object(
                                 'id', ss.id,
                                 'name', ss.name,
                                 'icon', ss.icon,
                                 'type', ss.type,
                                 'properties', COALESCE(props.properties, '[]'::jsonb)
                             )
                             ORDER BY ss.id
                         ),
                         '[]'::jsonb
                     )
                     FROM connector.supported_servers ss
                     LEFT JOIN LATERAL (
                         SELECT jsonb_agg(
                             jsonb_build_object(
                                 'id', ssp.id,
                                 'supported_server_id', ssp.supported_server_id,
                                 'property_key', ssp.property_key,
                                 'display_name', ssp.display_name,
                                 'default_value', ssp.default_value,
                                 'is_required', ssp.is_required,
                                 'order_id', ssp.order_id,
                                 'is_protected', ssp.is_protected
                             )
                             ORDER BY ssp.order_id NULLS LAST, ssp.id
                         ) AS properties
                         FROM connector.supported_server_properties ssp
                         WHERE ssp.supported_server_id = ss.id
                     ) props ON true
                     WHERE ss.show_in_console = true
                     """)) {
            return parseJsonArrayResult(ps);
        }
    }

    private JsonArray getServerStrategies(ServiceCall sc) throws SQLException {
        Integer supportedServerId = getOptionalInt(sc.getParams(), "supported_server_id");
        String strategyType = firstString(sc.getParams(), "type", "strategy_type");

        StringBuilder sql = new StringBuilder("""
                SELECT COALESCE(
                    jsonb_agg(
                        jsonb_build_object(
                            'id', id,
                            'name', name,
                            'path', path,
                            'type', type,
                            'is_default', is_default,
                            'supported_server_id', supported_server_id
                        )
                        ORDER BY supported_server_id, type, is_default DESC, id
                    ),
                    '[]'::jsonb
                )
                FROM connector.server_strategies
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (supportedServerId != null) {
            sql.append(" AND supported_server_id = ? ");
            args.add(supportedServerId);
        }
        if (strategyType != null && !strategyType.isBlank()) {
            sql.append(" AND type = ? ");
            args.add(strategyType);
        }

        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bind(ps, args);
            return parseJsonArrayResult(ps);
        }
    }

    private JsonArray getProtectedFields(ServiceCall sc) throws SQLException {
        Integer supportedServerId = getRequiredInt(sc.getParams(), "supported_server_id");
        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT COALESCE(
                         jsonb_agg(property_key ORDER BY order_id NULLS LAST, id),
                         '[]'::jsonb
                     )
                     FROM connector.supported_server_properties
                     WHERE supported_server_id = ?
                       AND is_protected = true
                     """)) {
            ps.setInt(1, supportedServerId);
            return parseJsonArrayResult(ps);
        }
    }

    private JsonObject getDefaultStrategyForCustomerServer(ServiceCall sc) throws SQLException {
        Integer customerServerId = getRequiredInt(sc.getParams(), "customer_server_id");
        String strategyType = firstString(sc.getParams(), "type", "strategy_type");
        if (strategyType == null || strategyType.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter: type");
        }

        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT jsonb_build_object(
                         'id', ss.id,
                         'name', ss.name,
                         'path', ss.path,
                         'type', ss.type,
                         'is_default', ss.is_default,
                         'supported_server_id', ss.supported_server_id
                     )
                     FROM connector.customer_server cs
                     JOIN connector.server_strategies ss
                       ON ss.supported_server_id = cs.supported_server_id
                     WHERE cs.id = ?
                       AND ss.type = ?
                       AND ss.is_default = true
                     ORDER BY ss.id
                     LIMIT 1
                     """)) {
            ps.setInt(1, customerServerId);
            ps.setString(2, strategyType);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getString(1) == null) {
                    throw new IllegalArgumentException(
                            "No default strategy found for customer server ID: " + customerServerId);
                }
                JsonElement parsed = JsonParser.parseString(rs.getString(1));
                return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
            }
        }
    }

    private JsonArray queryCustomerServers(ServiceCall sc) throws SQLException {
        String customerId = firstString(sc.getParams(), "customer_id");
        StringBuilder sql = new StringBuilder("""
                SELECT COALESCE(
                    jsonb_agg(
                        jsonb_build_object(
                            'id', cs.id,
                            'name', cs.name,
                            'type', ss.type,
                            'server_type', ss.name,
                            'connection_details', COALESCE(cs.connection_properties, '{}'::jsonb),
                            'additional_properties', '{}'::jsonb,
                            'updated_at', cs.updated_at,
                            'created_at', cs.created_at,
                            'supported_server_id', cs.supported_server_id
                        )
                        ORDER BY cs.updated_at DESC NULLS LAST, cs.id DESC
                    ),
                    '[]'::jsonb
                )
                FROM connector.customer_server cs
                JOIN connector.supported_servers ss
                  ON ss.id = cs.supported_server_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (customerId != null && !customerId.isBlank()) {
            sql.append(" AND cs.customer_id = ?::uuid ");
            args.add(customerId);
        }

        try (Connection conn = com.everyarrow.utilities.db.ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bind(ps, args);
            return parseJsonArrayResult(ps);
        }
    }

    private JsonArray parseJsonArrayResult(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getString(1) == null || rs.getString(1).isBlank()) {
                return new JsonArray();
            }
            JsonElement parsed = JsonParser.parseString(rs.getString(1));
            return parsed.isJsonArray() ? parsed.getAsJsonArray() : new JsonArray();
        }
    }

    private void bind(PreparedStatement ps, List<Object> args) throws SQLException {
        for (int i = 0; i < args.size(); i++) {
            Object value = args.get(i);
            if (value instanceof Integer intValue) {
                ps.setInt(i + 1, intValue);
            } else {
                ps.setString(i + 1, Objects.toString(value, null));
            }
        }
    }

    private Integer getOptionalInt(JsonObject object, String key) {
        if (object == null || key == null || !object.has(key) || object.get(key).isJsonNull()) {
            return null;
        }
        return object.get(key).getAsInt();
    }

    private Integer getRequiredInt(JsonObject object, String key) {
        Integer value = getOptionalInt(object, key);
        if (value == null) {
            throw new IllegalArgumentException("Missing required parameter: " + key);
        }
        return value;
    }

    // ── delete_orchestration: DB + Perch group delete ────────────────────────────

    private JsonObject deleteOrchestration(ServiceCall sc) throws Exception {
        JsonObject params = sc.getParams();

        JsonObject lookupParams = new JsonObject();
        lookupParams.addProperty("id", params.get("id").getAsString());
        lookupParams.addProperty("customer_id", firstString(params, "customer_id"));
        lookupParams.addProperty("project_id", requiredProjectId(params));
        JsonObject groupInfo = engineExecute(sc,
                PIPELINE + "get_pipeline_metadata_group_instrument_unit_id", lookupParams);
        String instrumentUnitGroupId = null;
        if (groupInfo.has("instrument_unit_id") && !groupInfo.get("instrument_unit_id").isJsonNull()) {
            instrumentUnitGroupId = groupInfo.get("instrument_unit_id").getAsString();
        } else if (groupInfo.has("data") && groupInfo.get("data").isJsonObject()) {
            JsonObject dataObj = groupInfo.getAsJsonObject("data");
            if (dataObj.has("instrument_unit_id") && !dataObj.get("instrument_unit_id").isJsonNull()) {
                instrumentUnitGroupId = dataObj.get("instrument_unit_id").getAsString();
            }
        }

        JsonObject response = engineExecute(sc, PIPELINE + sc.getType(), sc.getParams());

        if (instrumentUnitGroupId != null) {
            try {
                JsonObject deleteParams = new JsonObject();
                deleteParams.addProperty("group_id", instrumentUnitGroupId);
                if (params.has("customer_id") && !params.get("customer_id").isJsonNull())
                    deleteParams.add("customer_id", params.get("customer_id"));
                if (params.has("_api_key"))
                    deleteParams.add("_api_key", params.get("_api_key"));
                perchHelper().executeObject(sc, "delete_group", deleteParams);
            } catch (Exception e) {
                logger.error("[deleteOrchestration] Failed to delete perch group {}: {}",
                        instrumentUnitGroupId, e.getMessage());
            }
        }
        return response;
    }

    // ── test_connection: Dittoe IOServer ──────────────────────────────────────────

    private Resource buildPlaceholderResource(JsonObject serverJson, boolean isSource) {
        if (!serverJson.has("type") || !serverJson.has("connectionDetails")) {
            return null;
        }

        String serverType = serverJson.get("type").getAsString();
        JsonObject connectionDetails = serverJson.getAsJsonObject("connectionDetails");
        String detailKey = serverType.toLowerCase() + "Type";
        if (!connectionDetails.has(detailKey)) {
            return null;
        }

        String concreteType = connectionDetails.get(detailKey).getAsString();
        String connectorName = concreteType.replace("Server", "").toLowerCase();
        if (!connectorName.equals("sftp") && !connectorName.equals("ftp") && !connectorName.equals("localfile")) {
            return null;
        }

        String strategyNamespace = "com.everyarrow.dittoe.io.file.servers.%s.%s.strategy.CSV%sStrategy"
                .formatted(connectorName, isSource ? "reader" : "writer", isSource ? "Read" : "Write");

        Resource resource = new Resource();
        resource.setResourceName("connection_test.csv");
        resource.setStrategy(strategyNamespace);
        return resource;
    }

    private String testConnection(ServiceCall sc) {
        JsonObject serverJson = sc.getParams().get("server").getAsJsonObject().deepCopy();
        normalizeServerConnectionDetails(serverJson);
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(ConsoleDispatchHandler.class.getClassLoader());
        Resource resource = buildPlaceholderResource(serverJson, true);
        try (IOServer server = PipelineMetadataUtils.deserializeServer(serverJson, resource, true)) {
            server.init();
            server.testConnection();
        } catch (Exception e) {
            ConnectionFailure failure = describeConnectionFailure(e, serverJson);
            throw new ConnectionTestException(failure.code(), failure.message(), e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
        JsonObject ok = new JsonObject();
        ok.addProperty("success", true);
        return ok.toString();
    }

    static ConnectionFailure describeConnectionFailure(Throwable error, JsonObject serverJson) {
        String endpoint = connectionEndpoint(serverJson);
        String messages = exceptionMessages(error).toLowerCase(java.util.Locale.ROOT);
        Throwable root = rootCause(error);

        if (root instanceof java.net.SocketTimeoutException
                || messages.contains("connect timed out")
                || messages.contains("connection timed out")) {
            return new ConnectionFailure(
                    "connection_timeout",
                    "Could not reach the database at " + endpoint + " before the connection timed out.");
        }
        if (root instanceof java.net.UnknownHostException
                || messages.contains("unknown host")
                || messages.contains("name or service not known")) {
            return new ConnectionFailure(
                    "host_not_found",
                    "The database host for " + endpoint + " could not be resolved.");
        }
        if (root instanceof java.net.ConnectException
                || messages.contains("connection refused")) {
            return new ConnectionFailure(
                    "connection_refused",
                    "The database at " + endpoint + " refused the connection.");
        }
        if (messages.contains("password authentication failed")
                || messages.contains("authentication failed")
                || messages.contains("access denied for user")
                || messages.contains("login failed for user")) {
            return new ConnectionFailure(
                    "authentication_failed",
                    "The database rejected the supplied username or password.");
        }
        if (messages.contains("database") && messages.contains("does not exist")) {
            return new ConnectionFailure(
                    "database_not_found",
                    "The requested database does not exist or is not accessible to this user.");
        }
        if (messages.contains("permission denied")
                || messages.contains("insufficient privilege")
                || messages.contains("not authorized")) {
            return new ConnectionFailure(
                    "permission_denied",
                    "Connected to the database, but this user does not have the required permission.");
        }
        if (messages.contains("ssl")
                || messages.contains("certificate")
                || messages.contains("handshake")) {
            return new ConnectionFailure(
                    "secure_connection_failed",
                    "Could not establish a secure connection to the database. Check its SSL settings and certificates.");
        }
        return new ConnectionFailure(
                "connection_failed",
                "Could not connect to the database at " + endpoint + " using the supplied settings.");
    }

    private static String connectionEndpoint(JsonObject serverJson) {
        JsonObject details = serverJson != null
                && serverJson.has("connectionDetails")
                && serverJson.get("connectionDetails").isJsonObject()
                ? serverJson.getAsJsonObject("connectionDetails")
                : new JsonObject();
        String host = firstString(details, "host");
        String port = firstString(details, "port");
        if (host == null || host.isBlank()) {
            return "the configured host";
        }
        return port == null || port.isBlank() ? host : host + ":" + port;
    }

    private static String exceptionMessages(Throwable error) {
        StringBuilder messages = new StringBuilder();
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                if (!messages.isEmpty()) messages.append(' ');
                messages.append(current.getMessage());
            }
            current = current.getCause();
        }
        return messages.toString();
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    record ConnectionFailure(String code, String message) {}

    private static final class ConnectionTestException extends RuntimeException {
        private final String code;

        private ConnectionTestException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }
    }

    // ── get_server_resources: Dittoe IOServer resource list ──────────────────────

    private String getServerResources(ServiceCall sc) {
        JsonObject serverJson = sc.getParams().get("server").getAsJsonObject().deepCopy();
        normalizeServerConnectionDetails(serverJson);
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(ConsoleDispatchHandler.class.getClassLoader());
        try (IOServer server = PipelineMetadataUtils.deserializeServer(serverJson, null, true)) {
            server.init();
            JsonArray resources = new JsonArray();
            for (Resource resource : server.getResources()) {
                resources.add(PipelineMetadataUtils.serializeResource(resource, false));
            }
            return resources.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    // ── get_resource_fields: Dittoe IOServer field introspection ──────────────────

    private String getResourceFields(ServiceCall sc) {
        JsonObject serverJson = sc.getParams().get("server").getAsJsonObject().deepCopy();
        normalizeServerConnectionDetails(serverJson);
        JsonObject resourceJson = sc.getParams().get("resource").getAsJsonObject();
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(ConsoleDispatchHandler.class.getClassLoader());
        Resource resource = PipelineMetadataUtils.deserializeResource(resourceJson, true);
        try (IOServer server = PipelineMetadataUtils.deserializeServer(serverJson, resource, true)) {
            server.init();
            Map<String, List<Field>> fields = server.getResourcesFields(List.of(resource));
            JsonArray fieldsJson = PipelineMetadataUtils.serializeFields(
                    fields.get(resource.getResourceName()), true);
            return fieldsJson.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    // ── preview: Dittoe pipeline preview ─────────────────────────────────────────

    private String preview(ServiceCall sc) {
        final ClassLoader pluginCL = ConsoleDispatchHandler.class.getClassLoader();
        CompletableFuture<String> future = CompletableFuture.supplyAsync(() -> {
            Thread.currentThread().setContextClassLoader(pluginCL);
            try {
                String pipelineMetadataId = sc.getParams().get("id").getAsString();
                String customerId = sc.getParams().get("customer_id").getAsString();
                String projectId = requiredProjectId(sc.getParams());
                PipelineMetadata pm = postgresHelper.getDeserializedPipelineMetadata(
                        pipelineMetadataId, customerId, projectId);
                com.everyarrow.dittoe.utility.metadata.MetadataRepositoryAPI.setPipelineMetadata(pm);
                IOServer server = (IOServer) pm.getSourceResourceToProcess().getServer();
                Reader reader = server.getReader();
                long dataCount = reader.getDataCount();
                if (dataCount == 0) return "[]";

                pm.getSourceResourceToProcess().getResourceProperties().put("limit", "100");
                DataStoreInterface ds = new JavaDataStore(
                        pm.getSourceResourceToProcess().getResourceName());
                DataStoreInterface.setDataStoreInterface(ds);

                SourceRetrieval sourceRetrieval = new SourceRetrieval(SourceRetrieval.class.getName(),
                        "Read source", Map.of(), pm, ds);
                sourceRetrieval.setStageStats(new PipelineExecutionStats.StageStats("preview-source"));
                sourceRetrieval.exec();
                if (ds.size() == 0) return "[]";
                Transformation transformation = new Transformation(Transformation.class.getName(),
                        "Transform", Map.of(), pm, ds);
                transformation.setStageStats(new PipelineExecutionStats.StageStats("preview-transform"));
                transformation.exec();

                JsonArray data = new JsonArray();
                for (int i = 0; i < ds.size(); i++) {
                    Map<String, Object> row = ds.get(i);
                    JsonObject rowJson = new JsonObject();
                    for (Map.Entry<String, Object> entry : row.entrySet()) {
                        rowJson.add(entry.getKey(), new JsonPrimitive(entry.getValue().toString()));
                    }
                    data.add(rowJson);
                }
                try { return data.toString(); }
                finally { try { server.close(); } catch (Exception ignored) {} }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        try { return future.get(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private void normalizeServerConnectionDetails(JsonObject serverJson) {
        if (serverJson != null
                && serverJson.has("connectionDetails")
                && serverJson.get("connectionDetails").isJsonObject()) {
            ServerHelper.decryptConnectionDetails(serverJson.getAsJsonObject("connectionDetails"));
        }
    }

    // ── get_pipeline_logs / get_pipeline_errors: EFS file read ──────────────────

    private String getPipelineLogs(ServiceCall sc) {
        try {
            JsonObject response = new JsonObject();
            java.nio.file.Path logFilePath = resolvePipelineExecutionBaseDir(sc).resolve("dittoe-engine.log");

            logger.info("Reading pipeline log file from path: {}", logFilePath);

            if (!logFilePath.toFile().exists()) {
                response.addProperty("error", "No log file found");
                return response.toString();
            }

            int requestedBytes = sc.getParams().has("tail_bytes")
                    ? sc.getParams().get("tail_bytes").getAsInt()
                    : 2 * 1024 * 1024;
            int tailBytes = Math.max(64 * 1024, Math.min(requestedBytes, 8 * 1024 * 1024));
            long fileSize = java.nio.file.Files.size(logFilePath);
            response.addProperty("content", readUtf8Tail(logFilePath, tailBytes));
            response.addProperty("fileType", "log");
            response.addProperty("fileSize", fileSize);
            response.addProperty("truncated", fileSize > tailBytes);
            return response.toString();
        } catch (IllegalStateException e) {
            if (e.getMessage() != null && e.getMessage().contains("No log directory found")) {
                JsonObject response = new JsonObject();
                response.addProperty("content", "Artifact location was not recorded for this execution.");
                response.addProperty("fileType", "log");
                response.addProperty("available", false);
                return response.toString();
            }
            logger.error("Error reading pipeline logs from EFS: {}", e.getMessage(), e);
            throw new RuntimeException(
                    "Error reading pipeline logs from EFS: " + e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Error reading pipeline logs from EFS: {}", e.getMessage(), e);
            throw new RuntimeException(
                    "Error reading pipeline logs from EFS: " + e.getMessage(), e);
        }
    }

    private String getPipelineExecutionSummary(ServiceCall sc) {
        try {
            java.nio.file.Path baseDir = resolvePipelineExecutionBaseDir(sc);
            java.nio.file.Path summaryPath = resolveExecutionSummaryPath(baseDir);
            if (summaryPath != null) {
                try {
                    JsonElement artifact = com.google.gson.JsonParser.parseString(
                            java.nio.file.Files.readString(summaryPath));
                    if (!artifact.isJsonObject()) {
                        throw new IllegalStateException("Runner summary.json must contain a JSON object");
                    }
                    return normalizeExecutionSummary(artifact.getAsJsonObject(), "reported").toString();
                } catch (Exception malformed) {
                    logger.warn("Ignoring malformed runner summary at {}: {}", summaryPath, malformed.getMessage());
                    JsonObject unavailable = emptyExecutionSummary();
                    unavailable.addProperty("available", false);
                    unavailable.addProperty("malformed", true);
                    unavailable.addProperty("message", "Summary artifact is malformed");
                    return unavailable.toString();
                }
            }

            java.nio.file.Path logPath = baseDir.resolve("dittoe-engine.log");
            if (java.nio.file.Files.isRegularFile(logPath)) {
                return parseLegacyExecutionSummary(readUtf8Tail(logPath, 256 * 1024)).toString();
            }

            JsonObject missing = emptyExecutionSummary();
            missing.addProperty("available", false);
            missing.addProperty("message", "Summary not reported");
            return missing.toString();
        } catch (IllegalStateException e) {
            if (e.getMessage() != null && e.getMessage().contains("No log directory found")) {
                JsonObject pending = emptyExecutionSummary();
                pending.addProperty("available", false);
                pending.addProperty("message", "Artifact location was not recorded for this execution.");
                return pending.toString();
            }
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Error reading pipeline summary from EFS: " + e.getMessage(), e);
        }
    }

    private JsonObject normalizeExecutionSummary(JsonObject source, String defaultProvenance) {
        JsonObject result = emptyExecutionSummary();
        result.addProperty("available", true);
        JsonObject statistics = result.getAsJsonObject("statistics");
        JsonObject provenance = result.getAsJsonObject("provenance");

        copySummaryNumber(source, statistics, provenance, "rowsRead", defaultProvenance,
                "rowsRead", "rows_read", "recordsRead");
        copySummaryNumber(source, statistics, provenance, "rowsWritten", defaultProvenance,
                "rowsWritten", "rows_written", "recordsWritten");
        copySummaryNumber(source, statistics, provenance, "rowsSkipped", defaultProvenance,
                "rowsSkipped", "rows_skipped", "skippedRows");
        copySummaryNumber(source, statistics, provenance, "errorRowCount", defaultProvenance,
                "errorRowCount", "errorRows", "error_rows");
        copySummaryNumber(source, statistics, provenance, "warningCount", defaultProvenance,
                "warningCount", "warnings", "warning_count");
        copySummaryNumber(source, statistics, provenance, "retriesAttempted", defaultProvenance,
                "retriesAttempted", "retries", "retry_count");
        copySummaryString(source, statistics, provenance, "dateStarted", defaultProvenance,
                "dateStarted", "startedAt", "start_time");
        copySummaryString(source, statistics, provenance, "dateFinished", defaultProvenance,
                "dateFinished", "finishedAt", "end_time");
        copySummaryNumber(source, statistics, provenance, "processingTimeMs", defaultProvenance,
                "processingTimeMs", "durationMs", "processing_time_ms");
        copySummaryBoolean(source, statistics, provenance, "isJobBatched", defaultProvenance,
                "isJobBatched", "batched", "is_batched");

        JsonElement stages = firstPresent(source, "stages", "stageTimings", "stage_timings");
        if (stages != null && stages.isJsonArray()) {
            statistics.add("stages", stages.deepCopy());
            provenance.addProperty("stages", defaultProvenance);
        }
        return result;
    }

    static java.nio.file.Path resolveExecutionSummaryPath(java.nio.file.Path executionBaseDir) {
        for (java.nio.file.Path candidate : java.util.List.of(
                executionBaseDir.resolve("summary.json"),
                executionBaseDir.getParent() == null
                        ? executionBaseDir.resolve("summary.json")
                        : executionBaseDir.getParent().resolve("summary.json"))) {
            if (java.nio.file.Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    static JsonObject parseLegacyExecutionSummary(String logs) {
        JsonObject result = emptyExecutionSummary();
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                "Execution\\s*summary.*?rowsRead=([\\d,]+).*?rowsWritten=([\\d,]+).*?errorRows=([\\d,]+)",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL).matcher(logs);
        if (!matcher.find()) {
            result.addProperty("available", false);
            result.addProperty("message", "Summary not reported");
            return result;
        }

        result.addProperty("available", true);
        JsonObject statistics = result.getAsJsonObject("statistics");
        JsonObject provenance = result.getAsJsonObject("provenance");
        statistics.addProperty("rowsRead", parseSummaryLong(matcher.group(1)));
        statistics.addProperty("rowsWritten", parseSummaryLong(matcher.group(2)));
        statistics.addProperty("errorRowCount", parseSummaryLong(matcher.group(3)));
        provenance.addProperty("rowsRead", "reported");
        provenance.addProperty("rowsWritten", "reported");
        provenance.addProperty("errorRowCount", "reported");
        return result;
    }

    private static JsonObject emptyExecutionSummary() {
        JsonObject result = new JsonObject();
        result.add("statistics", new JsonObject());
        JsonObject provenance = new JsonObject();
        for (String field : java.util.List.of(
                "rowsRead", "rowsWritten", "rowsSkipped", "errorRowCount",
                "warningCount", "retriesAttempted", "dateStarted", "dateFinished",
                "processingTimeMs", "isJobBatched", "stages")) {
            provenance.addProperty(field, "unavailable");
        }
        result.add("provenance", provenance);
        return result;
    }

    private void copySummaryNumber(JsonObject source, JsonObject target, JsonObject provenance,
                                   String targetName, String sourceLabel, String... sourceNames) {
        JsonElement value = firstPresent(source, sourceNames);
        if (value == null || value.isJsonNull()) return;
        try {
            target.addProperty(targetName, value.getAsLong());
            provenance.addProperty(targetName, sourceLabel);
        } catch (Exception ignored) {
            logger.warn("Ignoring non-numeric runner summary field {}", targetName);
        }
    }

    private void copySummaryString(JsonObject source, JsonObject target, JsonObject provenance,
                                   String targetName, String sourceLabel, String... sourceNames) {
        JsonElement value = firstPresent(source, sourceNames);
        if (value == null || value.isJsonNull()) return;
        target.addProperty(targetName, value.getAsString());
        provenance.addProperty(targetName, sourceLabel);
    }

    private void copySummaryBoolean(JsonObject source, JsonObject target, JsonObject provenance,
                                    String targetName, String sourceLabel, String... sourceNames) {
        JsonElement value = firstPresent(source, sourceNames);
        if (value == null || value.isJsonNull()) return;
        try {
            target.addProperty(targetName, value.getAsBoolean());
            provenance.addProperty(targetName, sourceLabel);
        } catch (Exception ignored) {
            logger.warn("Ignoring non-boolean runner summary field {}", targetName);
        }
    }

    private JsonElement firstPresent(JsonObject source, String... names) {
        for (String name : names) {
            if (source.has(name)) return source.get(name);
        }
        if (source.has("statistics") && source.get("statistics").isJsonObject()) {
            JsonObject nested = source.getAsJsonObject("statistics");
            for (String name : names) {
                if (nested.has(name)) return nested.get(name);
            }
        }
        return null;
    }

    private static long parseSummaryLong(String value) {
        return Long.parseLong(value.replace(",", ""));
    }

    static String readUtf8Tail(java.nio.file.Path path, int maxBytes) throws java.io.IOException {
        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(path.toFile(), "r")) {
            long start = Math.max(0, file.length() - maxBytes);
            file.seek(start);
            byte[] bytes = new byte[(int) (file.length() - start)];
            file.readFully(bytes);
            String content = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            if (start == 0) return content;

            int firstLineBreak = content.indexOf('\n');
            return firstLineBreak >= 0 ? content.substring(firstLineBreak + 1) : content;
        }
    }

    private String getPipelineErrors(ServiceCall sc) {
        try {
            JsonObject response = new JsonObject();
            java.nio.file.Path baseDir = resolvePipelineExecutionBaseDir(sc);

            // Try known error file names in order of preference
            java.nio.file.Path errorFilePath = null;
            String fileType = "log";
            for (String candidate : new String[]{"write-error-rows.csv", "dittoe-engine.error.log"}) {
                java.nio.file.Path p = baseDir.resolve(candidate);
                if (p.toFile().exists()) {
                    errorFilePath = p;
                    fileType = candidate.endsWith(".csv") ? "csv" : "log";
                    break;
                }
            }

            logger.info("Reading error file from path: {}", errorFilePath);

            if (errorFilePath == null) {
                response.addProperty("error", "No error file found");
                return response.toString();
            }

            String fileContent = java.nio.file.Files.readString(errorFilePath);
            response.addProperty("content", fileContent);
            response.addProperty("fileType", fileType);
            return response.toString();
        } catch (IllegalStateException e) {
            if (e.getMessage() != null && e.getMessage().contains("No log directory found")) {
                JsonObject response = new JsonObject();
                response.addProperty("content", "Artifact location was not recorded for this execution.");
                response.addProperty("fileType", "log");
                response.addProperty("available", false);
                return response.toString();
            }
            logger.error("Error reading pipeline errors from EFS: {}", e.getMessage(), e);
            throw new RuntimeException(
                    "Error reading pipeline errors from EFS: " + e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Error reading pipeline errors from EFS: {}", e.getMessage(), e);
            throw new RuntimeException(
                    "Error reading pipeline errors from EFS: " + e.getMessage(), e);
        }
    }

    private java.nio.file.Path resolvePipelineExecutionBaseDir(ServiceCall sc) throws Exception {
        String pipelineExecutionId = sc.getParams().get("pipeline_execution_id").getAsString();
        String efsBasePath = Environment.getInstance().get("EFS_MOUNT_PATH");
        if (efsBasePath == null || efsBasePath.isEmpty())
            throw new IllegalStateException("EFS_MOUNT_PATH environment variable is not set");

        String customerId = sc.getParams().get("customer_id").getAsString();
        String orchestrationId = sc.getParams().get("orchestration_id").getAsString();
        String groupExecutionId = sc.getParams().get("group_execution_id").getAsString();
        JsonObject execParams = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(pipelineExecutionId);
        execParams.add("ids", ids);
        execParams.addProperty("customer_id", customerId);
        if (sc.getParams().has("_api_key"))
            execParams.add("_api_key", sc.getParams().get("_api_key"));

        JsonObject execResult = perchHelper().executeObject(sc, "get_instrument_executions", execParams);
        JsonArray executions = execResult.has("data") && execResult.get("data").isJsonArray()
                ? execResult.getAsJsonArray("data") : new JsonArray();
        for (JsonElement element : executions) {
            if (element.isJsonObject() && element.getAsJsonObject().has("id")
                    && pipelineExecutionId.equals(element.getAsJsonObject().get("id").getAsString())) {
                return com.everyarrow.eventengine.plugins.console.domain.logs.RecordedExecutionArtifacts.logDirectory(
                        java.nio.file.Path.of(efsBasePath), element.getAsJsonObject(), customerId,
                        requiredProjectId(sc.getParams()), orchestrationId, groupExecutionId,
                        sc.getParams().get("pipeline_id").getAsString(), pipelineExecutionId);
            }
        }
        throw new IllegalStateException("No execution found for pipelineExecutionId: " + pipelineExecutionId);
    }

    private String getPipelineMetadataGroups(ServiceCall sc) throws SQLException {
        String customerId = sc.getParams().get("customer_id").getAsString();
        String projectId = requiredProjectId(sc.getParams());
        String include = sc.getParams().has("include_pipeline_metadata")
                && !sc.getParams().get("include_pipeline_metadata").isJsonNull()
                ? sc.getParams().get("include_pipeline_metadata").getAsString().trim().toLowerCase(Locale.ROOT)
                : "no";

        if ("none".equals(include)) {
            include = "no";
        }

        if (!Set.of("no", "names_only", "full").contains(include)) {
            throw new IllegalArgumentException(
                    "Invalid include_pipeline_metadata option: \"" + include
                            + "\". Must be one of \"no\", \"names_only\", \"full\".");
        }

        String sql = switch (include) {
            case "names_only" -> """
                    WITH groups AS (
                        SELECT
                            pmg.id,
                            pmg.name,
                            pmg.description,
                            pmg.project_id,
                            pmg.created_at,
                            pmg.updated_at,
                            pmg.is_created_by_system
                        FROM pipeline.pipeline_metadata_group pmg
                        WHERE pmg.customer_id = ?::uuid
                          AND pmg.project_id = ?::uuid
                    ),
                    latest_mapping AS (
                        SELECT group_id, id
                        FROM (
                            SELECT
                                pmgm.group_id,
                                pmgm.id,
                                ROW_NUMBER() OVER (
                                    PARTITION BY pmgm.group_id, pmgm.id
                                    ORDER BY pmgm.updated_at DESC
                                ) AS rn
                            FROM pipeline.pipeline_metadata_group_mapping pmgm
                            WHERE pmgm.is_deleted = FALSE
                        ) ranked
                        WHERE rn = 1
                    ),
                    metadata_names AS (
                        SELECT
                            lm.group_id,
                            JSONB_AGG(
                                JSONB_BUILD_OBJECT(
                                    'id', pm.id,
                                    'name', pm.name
                                )
                                ORDER BY pm.name
                            ) AS pipeline_metadata_list
                        FROM latest_mapping lm
                        JOIN pipeline.pipeline_metadata pm
                          ON pm.id = lm.id
                         AND pm.customer_id = ?::uuid
                         AND pm.project_id = ?::uuid
                        GROUP BY lm.group_id
                    )
                    SELECT COALESCE(
                        JSONB_AGG(
                            JSONB_BUILD_OBJECT(
                                'id', g.id,
                                'name', g.name,
                                'description', g.description,
                                'project_id', g.project_id,
                                'created_at', g.created_at,
                                'updated_at', g.updated_at,
                                'is_created_by_system', g.is_created_by_system,
                                'pipelineMetadataList', COALESCE(mn.pipeline_metadata_list, '[]'::jsonb)
                            )
                            ORDER BY g.created_at DESC
                        ),
                        '[]'::jsonb
                    )
                    FROM groups g
                    LEFT JOIN metadata_names mn
                      ON mn.group_id = g.id
                    """;
            case "full" -> """
                    WITH groups AS (
                        SELECT
                            pmg.id,
                            pmg.name,
                            pmg.description,
                            pmg.project_id,
                            pmg.created_at,
                            pmg.updated_at,
                            pmg.is_created_by_system
                        FROM pipeline.pipeline_metadata_group pmg
                        WHERE pmg.customer_id = ?::uuid
                          AND pmg.project_id = ?::uuid
                    ),
                    latest_mapping AS (
                        SELECT group_id, id
                        FROM (
                            SELECT
                                pmgm.group_id,
                                pmgm.id,
                                ROW_NUMBER() OVER (
                                    PARTITION BY pmgm.group_id, pmgm.id
                                    ORDER BY pmgm.updated_at DESC
                                ) AS rn
                            FROM pipeline.pipeline_metadata_group_mapping pmgm
                            WHERE pmgm.is_deleted = FALSE
                        ) ranked
                        WHERE rn = 1
                    ),
                    metadata_full AS (
                        SELECT
                            lm.group_id,
                            JSONB_AGG(pm.pipeline_metadata::jsonb ORDER BY pm.updated_at DESC) AS pipeline_metadata_list
                        FROM latest_mapping lm
                        JOIN pipeline.pipeline_metadata pm
                          ON pm.id = lm.id
                         AND pm.customer_id = ?::uuid
                         AND pm.project_id = ?::uuid
                        GROUP BY lm.group_id
                    ),
                    dependency_cte AS (
                        SELECT
                            pmd.group_id,
                            JSONB_AGG(
                                JSONB_BUILD_OBJECT(
                                    'groupId', pmd.group_id,
                                    'pipelineMetadataId', pmd.id,
                                    'dependentPipelineMetadataId', pmd.depends_on_id,
                                    'runOnErrors', pmd.run_on_errors
                                )
                                ORDER BY pmd.updated_at DESC
                            ) AS dependencies
                        FROM pipeline.pipeline_metadata_dependency pmd
                        WHERE pmd.is_deleted = FALSE
                        GROUP BY pmd.group_id
                    )
                    SELECT COALESCE(
                        JSONB_AGG(
                            JSONB_BUILD_OBJECT(
                                'id', g.id,
                                'name', g.name,
                                'description', g.description,
                                'project_id', g.project_id,
                                'created_at', g.created_at,
                                'updated_at', g.updated_at,
                                'is_created_by_system', g.is_created_by_system,
                                'pipelineMetadataList', COALESCE(mf.pipeline_metadata_list, '[]'::jsonb),
                                'dependencies', COALESCE(dc.dependencies, '[]'::jsonb)
                            )
                            ORDER BY g.created_at DESC
                        ),
                        '[]'::jsonb
                    )
                    FROM groups g
                    LEFT JOIN metadata_full mf
                      ON mf.group_id = g.id
                    LEFT JOIN dependency_cte dc
                      ON dc.group_id = g.id
                    """;
            default -> """
                    SELECT COALESCE(
                        JSONB_AGG(
                            JSONB_BUILD_OBJECT(
                                'id', pmg.id,
                                'name', pmg.name,
                                'description', pmg.description,
                                'project_id', pmg.project_id,
                                'created_at', pmg.created_at,
                                'updated_at', pmg.updated_at,
                                'is_created_by_system', pmg.is_created_by_system
                            )
                            ORDER BY pmg.created_at DESC
                        ),
                        '[]'::jsonb
                    )
                    FROM pipeline.pipeline_metadata_group pmg
                    WHERE pmg.customer_id = ?::uuid
                      AND pmg.project_id = ?::uuid
                    """;
        };

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customerId);
            ps.setString(2, projectId);
            if ("names_only".equals(include) || "full".equals(include)) {
                ps.setString(3, customerId);
                ps.setString(4, projectId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString(1);
                }
            }
        }
        return "[]";
    }

    private JsonArray getPipelineMetadatas(ServiceCall sc) throws Exception {
        String customerId = sc.getParams().get("customer_id").getAsString();
        String projectId = requiredProjectId(sc.getParams());
        String infoLevel = firstString(sc.getParams(), "info_level");
        if (infoLevel == null || infoLevel.isBlank()) {
            infoLevel = "default";
        }
        infoLevel = infoLevel.trim().toLowerCase(Locale.ROOT);
        if (!Set.of("basic", "default").contains(infoLevel)) {
            throw new IllegalArgumentException("Invalid info_level: " + infoLevel);
        }

        String sql = "basic".equals(infoLevel)
                ? """
                    SELECT COALESCE(
                        jsonb_agg(
                            jsonb_build_object(
                                'id', pm.id,
                                'name', pm.name,
                                'project_id', pm.project_id,
                                'created_at', pm.created_at,
                                'updated_at', pm.updated_at,
                                'pipeline_metadata',
                                    jsonb_build_object(
                                        'id', pm.id,
                                        'shortName', pm.pipeline_metadata::jsonb->>'shortName',
                                        'sourceResourceToProcess', jsonb_build_object(
                                            'serverType', jsonb_build_object('id', sss.id, 'name', sss.name)
                                        ),
                                        'targetResourceToProcess', jsonb_build_object(
                                            'serverType', jsonb_build_object('id', tss.id, 'name', tss.name)
                                        )
                                    )
                            )
                            ORDER BY pm.id
                        ),
                        '[]'::jsonb
                    )
                    FROM pipeline.pipeline_metadata pm
                    JOIN connector.customer_server scs ON scs.id = pm.source_server_id
                    JOIN connector.customer_server tcs ON tcs.id = pm.target_server_id
                    JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
                    JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
                    WHERE pm.customer_id = ?::uuid
                      AND pm.project_id = ?::uuid
                    """
                : """
                    SELECT COALESCE(
                        jsonb_agg(
                            jsonb_build_object(
                                'id', pm.id,
                                'name', pm.name,
                                'project_id', pm.project_id,
                                'created_at', pm.created_at,
                                'updated_at', pm.updated_at,
                                'source_supported_server_id', sss.id,
                                'target_supported_server_id', tss.id,
                                'pipeline_metadata',
                                    jsonb_set(
                                        jsonb_set(
                                            jsonb_set(
                                                jsonb_set(
                                                    pm.pipeline_metadata::jsonb,
                                                    '{sourceResourceToProcess,server}',
                                                    jsonb_build_object(
                                                        'id', scs.id,
                                                        'name', scs.name,
                                                        'type', sss.type,
                                                        'connectionDetails',
                                                        COALESCE(scs.connection_properties, '{}'::jsonb)
                                                          || jsonb_build_object(
                                                               lower(sss.type) || 'Type',
                                                               regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                                                             ),
                                                        'additionalProperties', '{}'::jsonb
                                                    ),
                                                    true
                                                ),
                                                '{sourceResourceToProcess,serverType}',
                                                jsonb_build_object('id', sss.id, 'name', sss.name),
                                                true
                                            ),
                                            '{targetResourceToProcess,server}',
                                            jsonb_build_object(
                                                'id', tcs.id,
                                                'name', tcs.name,
                                                'type', tss.type,
                                                'connectionDetails',
                                                COALESCE(tcs.connection_properties, '{}'::jsonb)
                                                  || jsonb_build_object(
                                                       lower(tss.type) || 'Type',
                                                       regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                                                     ),
                                                'additionalProperties', '{}'::jsonb
                                            ),
                                            true
                                        ),
                                        '{targetResourceToProcess,serverType}',
                                        jsonb_build_object('id', tss.id, 'name', tss.name),
                                        true
                                    )
                            )
                            ORDER BY pm.id
                        ),
                        '[]'::jsonb
                    )
                    FROM pipeline.pipeline_metadata pm
                    JOIN connector.customer_server scs ON scs.id = pm.source_server_id
                    JOIN connector.customer_server tcs ON tcs.id = pm.target_server_id
                    JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
                    JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
                    WHERE pm.customer_id = ?::uuid
                      AND pm.project_id = ?::uuid
                    """;

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customerId);
            ps.setString(2, projectId);
            JsonArray results = parseJsonArrayResult(ps);

            if ("default".equals(infoLevel)) {
                for (JsonElement element : results) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject row = element.getAsJsonObject();
                    if (!row.has("pipeline_metadata") || !row.get("pipeline_metadata").isJsonObject()) {
                        continue;
                    }

                    JsonObject pipelineMetadata = row.getAsJsonObject("pipeline_metadata");
                    Integer sourceSupportedServerId = getOptionalInt(row, "source_supported_server_id");
                    Integer targetSupportedServerId = getOptionalInt(row, "target_supported_server_id");

                    if (sourceSupportedServerId != null
                            && pipelineMetadata.has("sourceResourceToProcess")
                            && pipelineMetadata.getAsJsonObject("sourceResourceToProcess").has("server")) {
                        PostgresHelper.getProtectedFields(sourceSupportedServerId);
                        postgresHelper.decryptServer(
                                pipelineMetadata.getAsJsonObject("sourceResourceToProcess").getAsJsonObject("server"),
                                sourceSupportedServerId);
                    }
                    if (targetSupportedServerId != null
                            && pipelineMetadata.has("targetResourceToProcess")
                            && pipelineMetadata.getAsJsonObject("targetResourceToProcess").has("server")) {
                        postgresHelper.decryptServer(
                                pipelineMetadata.getAsJsonObject("targetResourceToProcess").getAsJsonObject("server"),
                                targetSupportedServerId);
                    }

                    row.remove("source_supported_server_id");
                    row.remove("target_supported_server_id");
                }
            }

            return results;
        }
    }

    private JsonArray getPipelineMetadataGroupDag(ServiceCall sc) throws SQLException {
        String customerId = sc.getParams().get("customer_id").getAsString();
        String projectId = requiredProjectId(sc.getParams());
        String pipelineGroupId = firstString(sc.getParams(), "pipeline_group_id", "id");

        String sql = """
                WITH latest_mapping AS (
                    SELECT group_id, id
                    FROM (
                        SELECT
                            pmgm.group_id,
                            pmgm.id,
                            ROW_NUMBER() OVER (
                                PARTITION BY pmgm.group_id, pmgm.id
                                ORDER BY pmgm.updated_at DESC
                            ) AS rn
                        FROM pipeline.pipeline_metadata_group_mapping pmgm
                        WHERE pmgm.is_deleted = FALSE
                          AND pmgm.project_id = ?::uuid
                    ) ranked
                    WHERE rn = 1
                ),
                dag_nodes AS (
                    SELECT
                        lm.group_id,
                        pm.id AS node_id,
                        pm.name AS label,
                        (
                            SELECT jsonb_agg(dep.depends_on_id::text ORDER BY dep.depends_on_id)
                            FROM pipeline.pipeline_metadata_dependency dep
                            WHERE dep.id = pm.id
                              AND dep.group_id = lm.group_id
                              AND dep.is_deleted = FALSE
                        ) AS dependencies
                    FROM latest_mapping lm
                    JOIN pipeline.pipeline_metadata pm ON pm.id = lm.id
                    JOIN pipeline.pipeline_metadata_group g ON g.id = lm.group_id
                    WHERE g.customer_id = ?::uuid
                      AND g.project_id = ?::uuid
                      AND pm.project_id = ?::uuid
                      AND (?::uuid IS NULL OR lm.group_id = ?::uuid)
                )
                SELECT COALESCE(
                    jsonb_agg(
                        jsonb_build_object(
                            'id', node_id::text,
                            'data', jsonb_build_object(
                                'label', label,
                                'metadata_id', node_id::text
                            ),
                            'dependencies', COALESCE(dependencies, '[]'::jsonb)
                        )
                    ),
                    '[]'::jsonb
                )
                FROM dag_nodes
                """;

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, projectId);
            ps.setString(2, customerId);
            ps.setString(3, projectId);
            ps.setString(4, projectId);
            if (pipelineGroupId == null || pipelineGroupId.isBlank()) {
                ps.setNull(5, java.sql.Types.OTHER);
                ps.setNull(6, java.sql.Types.OTHER);
            } else {
                ps.setString(5, pipelineGroupId);
                ps.setString(6, pipelineGroupId);
            }
            return parseJsonArrayResult(ps);
        }
    }

    private JsonArray getPipelineMetadataGroupSchedules(ServiceCall sc) throws SQLException {
        String customerId = sc.getParams().get("customer_id").getAsString();
        String projectId = requiredProjectId(sc.getParams());
        String groupId = firstString(sc.getParams(), "id", "pipelineMetadataGroupId", "pipeline_group_id");

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     SELECT COALESCE(jsonb_agg(row_to_json(sq)), '[]'::jsonb)
                     FROM (
                         SELECT pmgs.*
                         FROM pipeline.pipeline_metadata_group_schedule pmgs
                         JOIN pipeline.pipeline_metadata_group pmg
                           ON pmgs.pmdg_id = pmg.id
                          AND pmg.id = ?::uuid
                         WHERE pmg.customer_id = ?::uuid
                           AND pmg.project_id = ?::uuid
                         ORDER BY pmgs.created_at DESC, pmgs.id DESC
                     ) sq
                     """)) {
            ps.setString(1, groupId);
            ps.setString(2, customerId);
            ps.setString(3, projectId);
            return parseJsonArrayResult(ps);
        }
    }

    private String getPipelineMetadataNames(ServiceCall sc) throws SQLException {
        String customerId = sc.getParams().get("customer_id").getAsString();
        String projectId = requiredProjectId(sc.getParams());
        String sql = """
                WITH latest_mapping AS (
                    SELECT group_id, id AS pipeline_id
                    FROM (
                        SELECT
                            pmgm.group_id,
                            pmgm.id,
                            ROW_NUMBER() OVER (
                                PARTITION BY pmgm.group_id, pmgm.id
                                ORDER BY pmgm.updated_at DESC
                            ) AS rn
                        FROM pipeline.pipeline_metadata_group_mapping pmgm
                        WHERE pmgm.is_deleted = FALSE
                          AND pmgm.project_id = ?::uuid
                    ) ranked
                    WHERE rn = 1
                ),
                pipeline_groups AS (
                    SELECT
                        pm.id,
                        pm.name,
                        COALESCE(
                            JSONB_AGG(lm.group_id) FILTER (WHERE lm.group_id IS NOT NULL),
                            '[]'::jsonb
                        ) AS orchestration_ids
                    FROM pipeline.pipeline_metadata pm
                    LEFT JOIN latest_mapping lm
                      ON lm.pipeline_id = pm.id
                    WHERE pm.customer_id = ?::uuid
                      AND pm.project_id = ?::uuid
                    GROUP BY pm.id, pm.name
                )
                SELECT COALESCE(
                    JSONB_AGG(
                        JSONB_BUILD_OBJECT(
                            'id', id,
                            'name', name,
                            'orchestration_ids', orchestration_ids
                        )
                        ORDER BY id
                    ),
                    '[]'::jsonb
                )
                FROM pipeline_groups
                """;

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, projectId);
            ps.setString(2, customerId);
            ps.setString(3, projectId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString(1);
                }
            }
        }
        return "[]";
    }

    private JsonArray getOrchestrationsMetricsRows(ServiceCall sc) throws SQLException {
        String customerId = sc.getParams().get("customer_id").getAsString();
        String projectId = requiredProjectId(sc.getParams());
        String sql = """
                WITH rows AS (
                    SELECT
                        pmg.id AS orchestration_id,
                        pmg.name AS orchestration_name,
                        (
                            CASE
                                WHEN (current_timestamp AT TIME ZONE 'UTC')::time < pmgs.start_at::time
                                    THEN (current_timestamp AT TIME ZONE 'UTC')::date
                                ELSE ((current_timestamp AT TIME ZONE 'UTC')::date + 1)
                            END
                        ) + (pmgs.start_at - date_trunc('day', pmgs.start_at)) AS next_execution_date,
                        jsonb_agg(
                            jsonb_build_object(
                                'pipeline_id', pm.id,
                                'pipeline_name', pm.name,
                                'source_server_name', scs.name,
                                'target_server_name', tcs.name,
                                'source_resource_name', pm.pipeline_metadata::jsonb->'sourceResourceToProcess'->>'resourceName',
                                'target_resource_name', pm.pipeline_metadata::jsonb->'targetResourceToProcess'->>'resourceName',
                                'job_id', (
                                    SELECT behaviors->'properties'->>'jobId'
                                    FROM jsonb_array_elements(pm.pipeline_metadata::jsonb->'behaviors') behaviors
                                    WHERE behaviors->>'behaviorType' = 'Instrumentation'
                                    LIMIT 1
                                )
                            )
                        ) AS pipelines_metrics
                    FROM pipeline.pipeline_metadata_group pmg
                    JOIN pipeline.pipeline_metadata_group_mapping pmgm
                      ON pmgm.group_id = pmg.id
                     AND pmgm.is_deleted = FALSE
                    JOIN pipeline.pipeline_metadata pm
                      ON pmgm.id = pm.id
                    JOIN connector.customer_server scs
                      ON pm.source_server_id = scs.id
                    JOIN connector.customer_server tcs
                      ON pm.target_server_id = tcs.id
                    LEFT JOIN pipeline.pipeline_metadata_group_schedule pmgs
                      ON pmgs.pmdg_id = pmgm.group_id
                    WHERE pmg.customer_id = ?::uuid
                      AND pmg.project_id = ?::uuid
                      AND pmgm.project_id = ?::uuid
                      AND pm.project_id = ?::uuid
                    GROUP BY pmg.id, pmg.name, next_execution_date
                )
                SELECT COALESCE(
                    jsonb_agg(
                        jsonb_build_object(
                            'orchestration_id', r.orchestration_id,
                            'orchestration_name', r.orchestration_name,
                            'next_execution_date', r.next_execution_date,
                            'pipelines_metrics', COALESCE(r.pipelines_metrics, '[]'::jsonb)
                        )
                    ),
                    '[]'::jsonb
                )
                FROM rows r
                """;

        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customerId);
            ps.setString(2, projectId);
            ps.setString(3, projectId);
            ps.setString(4, projectId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String raw = rs.getString(1);
                    if (raw != null && !raw.isBlank()) {
                        JsonElement parsed = JsonParser.parseString(raw);
                        if (parsed.isJsonArray()) {
                            return parsed.getAsJsonArray();
                        }
                    }
                }
            }
        }
        return new JsonArray();
    }

    // ── get_orchestrations_metrics: multi-step DB + Perch merge ──────────────────

    private String getOrchestrationsMetrics(ServiceCall sc) {
        try {
            JsonArray responseArray = getOrchestrationsMetricsRows(sc);

            Map<String, JsonObject> orchestrationsMap = new HashMap<>();
            Map<String, JsonObject> pipelineMetricsMap = new HashMap<>();
            Map<String, String> jobIdToPipelineIdMap = new HashMap<>();

            for (JsonElement el : responseArray) {
                JsonObject row = el.getAsJsonObject();
                String name = row.get("orchestration_name").getAsString();
                JsonObject entry = new JsonObject();
                entry.addProperty("orchestration_id",
                        row.get("orchestration_id").getAsString());
                entry.addProperty("orchestration_name", name);
                if (existsAndNotNull(row, "next_execution_date"))
                    entry.addProperty("next_execution_date",
                            row.get("next_execution_date").getAsString());
                else
                    entry.add("next_execution_date", JsonNull.INSTANCE);

                JsonArray pipelines = new JsonArray();
                entry.add("pipelines_metrics", pipelines);

                for (JsonElement pEl : row.get("pipelines_metrics").getAsJsonArray()) {
                    JsonObject pm = pEl.getAsJsonObject();
                    String pid = pm.get("pipeline_id").getAsString();
                    if (!pipelineMetricsMap.containsKey(pid)) {
                        pipelineMetricsMap.put(pid, pm);
                        if (existsAndNotNull(pm, "job_id")) {
                            jobIdToPipelineIdMap.put(
                                    pm.remove("job_id").getAsString(), pid);
                        }
                        pipelines.add(pm);
                    } else {
                        pipelines.add(pipelineMetricsMap.get(pid));
                    }
                }
                orchestrationsMap.put(name, entry);
            }

            // Enrich with Perch job metrics
            if (!jobIdToPipelineIdMap.isEmpty()) {
                JsonObject metricsParams = new JsonObject();
                JsonArray jobIds = new JsonArray();
                jobIdToPipelineIdMap.keySet().forEach(jobIds::add);
                metricsParams.add("job_ids", jobIds);
                if (sc.getParams().has("_api_key"))
                    metricsParams.add("_api_key", sc.getParams().get("_api_key"));

                JsonObject metricsResult = perchHelper().executeObject(sc, "get_jobs_metrics", metricsParams);
                if (metricsResult.has("data") && metricsResult.get("data").isJsonArray()) {
                    for (JsonElement me : metricsResult.getAsJsonArray("data")) {
                        JsonObject m = me.getAsJsonObject();
                        String jobId = m.has("id") ? m.get("id").getAsString() : null;
                        String pid = jobIdToPipelineIdMap.get(jobId);
                        if (pid != null && pipelineMetricsMap.containsKey(pid)) {
                            JsonObject target = pipelineMetricsMap.get(pid);
                            if (m.has("executions"))
                                target.add("executions", m.get("executions"));
                            if (m.has("bytes"))
                                target.add("bytes", m.get("bytes"));
                            if (m.has("rows"))
                                target.add("rows", m.get("rows"));
                            if (m.has("lastExecutionDate"))
                                target.add("last_execution_date",
                                        m.get("lastExecutionDate"));
                        }
                    }
                }
            }

            // Enrich with last execution times
            if (!orchestrationsMap.isEmpty()) {
                JsonObject lastExecParams = new JsonObject();
                JsonArray names = new JsonArray();
                orchestrationsMap.keySet().forEach(names::add);
                lastExecParams.add("names", names);
                if (sc.getParams().has("_api_key"))
                    lastExecParams.add("_api_key", sc.getParams().get("_api_key"));

                JsonObject lastExecResult = perchHelper().executeObject(
                        sc,
                        "get_instrument_unit_last_executions_by_name",
                        lastExecParams);
                if (lastExecResult.has("data")
                        && lastExecResult.get("data").isJsonArray()) {
                    for (JsonElement le : lastExecResult.getAsJsonArray("data")) {
                        JsonObject exec = le.getAsJsonObject();
                        String n = exec.has("name")
                                ? exec.get("name").getAsString() : null;
                        if (n != null && orchestrationsMap.containsKey(n)
                                && exec.has("startTime")) {
                            orchestrationsMap.get(n).addProperty(
                                    "last_execution_date",
                                    exec.get("startTime").getAsString());
                        }
                    }
                }
            }

            JsonArray result = new JsonArray();
            orchestrationsMap.values().forEach(result::add);
            return result.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ── Accessors ────────────────────────────────────────────────────────────────

    public PostgresHelper getPostgresHelper() {
        return postgresHelper;
    }
}
