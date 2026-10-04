package com.everyarrow.eventengine.plugins.console;

import com.everyarrow.eventengine.plugins.console.processors.ConsoleDispatchHandler;
import com.everyarrow.eventengine.plugins.console.domain.ConsoleServiceContracts;
import com.everyarrow.eventengine.plugins.console.domain.ConsoleRealtimeRuntime;
import com.everyarrow.eventengine.plugins.console.domain.SocketIoService;
import com.everyarrow.eventengine.plugins.console.domain.logs.LogEventDispatcher;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.core.services.registry.ServiceRegistry;
import com.everyarrow.eventengine.core.services.runtime.GenericProcessHandler;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandler;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.plugin.BackgroundPlugin;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import com.everyarrow.eventengine.spi.services.ConsoleLogEmitter;
import com.everyarrow.eventengine.spi.services.RealtimeGateway;
import com.everyarrow.utilities.db.ConnectionPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * BackgroundPlugin that lifts the {@code everyarrow-console-service} into the
 * engine process.
 *
 * <h2>What this plugin manages</h2>
 * <ul>
 *   <li><b>Socket.IO integration</b> — consumes Event Manager's authenticated
 *       {@link RealtimeGateway} mounted at {@code /socket.io/*}.</li>
 *   <li><b>TCP log socket server</b> — receives structured log lines from
 *       runner instances via Log4j {@code SocketAppender}.</li>
 *   <li><b>JMS durable topic subscriber</b> — receives pipeline status updates
 *       published by the controller onto the status topic.</li>
 *   <li><b>REST handlers</b> — {@link ConsoleDispatchHandler} is
 *       registered with the engine's {@link ServiceRegistry} so the engine's
 *       existing REST servlet dispatches console-service events/queries.</li>
 * </ul>
 *
 * <h2>Cross-plugin service</h2>
 * A {@link ConsoleLogEmitter} implementation is registered in
 * {@link EnginePluginContext} after the console realtime runtime starts.
 * The controller plugin can resolve it for same-process short-circuit delivery of
 * status updates without going through the JMS topic.
 *
 * <h2>Environment variables consumed</h2>
 * <ul>
 *   <li>{@code CONSOLE_SERVICE_LOG_PORT} — TCP log socket port (default {@code 4560})</li>
 *   <li>{@code JMS_BROKER_URL}, {@code JMS_USERNAME}, {@code JMS_PASSWORD} — broker
 *       credentials read by {@code JmsConfig} / {@code JmsConnectionManager}</li>
 *   <li>{@code JMS_TOPIC_NAME}, {@code JMS_SUBSCRIPTION_NAME}, {@code JMS_CLIENT_ID}
 *       — durable topic subscription config read by {@code TapLogQueueReceiver}</li>
 * </ul>
 */
public class EveryArrowConsolePlugin implements BackgroundPlugin {

    private static final Logger logger = LoggerFactory.getLogger(EveryArrowConsolePlugin.class);
    private static final String CONSOLIDATED_DB_NAME = "EveryArrow";
    private static final String PLUGIN_ID = "everyarrow-console";
    private static final String HEALTH_SERVICE_TYPE = "get_supported_servers_with_properties";
    private static Engine engine;
    private static volatile ConsoleRealtimeRuntime realtimeRuntime;

    public static Engine getEngine() { return engine; }

    public static SocketIoService getSocketIoService() {
        ConsoleRealtimeRuntime runtime = realtimeRuntime;
        return runtime == null ? null : runtime.getSocketIoService();
    }

    /**
     * Phase 1 — called before network adapters start. Attaches console behavior
     * to the shared Event Manager realtime gateway.
     */
    @Override
    public void onPreStart(EnginePluginContext ctx) {
        engine = ctx.getService(Engine.class);
        registerConsoleServices(ctx);
        RealtimeGateway gateway = ctx.getService(RealtimeGateway.class);
        if (gateway == null) {
            throw new IllegalStateException("[console] RealtimeGateway not found in EnginePluginContext");
        }
        ConsoleRealtimeRuntime runtime = new ConsoleRealtimeRuntime(gateway);
        runtime.attach();
        realtimeRuntime = runtime;
    }

    /**
     * Phase 2 — called after Event Manager adapters have started. Starts the
     * console-owned TCP log and JMS services.
     *
     * <ol>
     *   <li>Registers {@link ConsoleDispatchHandler} with the engine's
     *       {@link ServiceRegistry} so the existing REST servlet routes console events
     *       and queries.</li>
     *   <li>Registers a {@link ConsoleLogEmitter} implementation backed by the
     *       console runtime for same-process status delivery.</li>
     * </ol>
     */
    @Override
    public void onStart(EnginePluginContext ctx) {
        logger.info("[console] Starting up");

        // The dispatch surface is registered in onPreStart so dependent-plugin
        // health checks can resolve it before background plugins are started.
        ConsoleRealtimeRuntime runtime = realtimeRuntime;
        if (runtime == null) {
            throw new IllegalStateException("[console] Realtime runtime was not prepared");
        }
        runtime.start();
        ctx.registerService(ConsoleLogEmitter.class, new SocketIoConsoleLogEmitter(
                runtime.getLogEventDispatcher(),
                runtime.getSocketIoService()));
        logger.info("[console] ConsoleLogEmitter registered in EnginePluginContext");

        logger.info("[console] Startup complete");
    }

    private void registerConsoleServices(EnginePluginContext ctx) {

        ServiceRegistry registry = ctx.getService(ServiceRegistry.class);
        if (registry == null) {
            throw new IllegalStateException("[console] ServiceRegistry not found in EnginePluginContext");
        }

        // Register DB service types that console plugin needs but aren't in the core registry.
        registerDbServiceType(registry, "registry.create_service_call_log");
        registerDbServiceType(registry, "registry.update_service_call_log_fn");
        registerDbServiceType(registry, "dittoe_swarm.pipeline.get_pipeline_metadata_group_instrument_unit_id");
        logger.info("[console] Registered 3 DB service types with ServiceRegistry");

        // Register unified console dispatch handler under a namespaced route so
        // it cannot collide with other plugin compatibility dispatchers.
        ConsoleDispatchHandler handler = new ConsoleDispatchHandler(engine);
        registerAuthenticatedHandler(registry, "get_console_zone_creation_options", handler);
        registerAuthenticatedHandler(registry, "create_console_zone_item", handler);
        registry.getDefinition("get_console_zone_creation_options").setSource("plugin:everyarrow-console");
        registry.getDefinition("create_console_zone_item").setSource("plugin:everyarrow-console");
        registerAuthenticatedHandler(registry, "get_secured_objects", handler);
        registerAuthenticatedHandler(registry, "principal_effective_capability_select", handler);
        registry.getDefinition("principal_effective_capability_select").setSource("plugin:everyarrow-console");
        registerAuthenticatedHandler(registry, "get_console_zone_item_access", handler);
        registry.getDefinition("get_console_zone_item_access").setSource("plugin:everyarrow-console");
        registry.getDefinition("get_secured_objects").setSource("plugin:everyarrow-console");
        registerAuthenticatedHandler(registry, "dittoe.run.prepare_saved",
                new com.everyarrow.eventengine.plugins.console.processors.SavedRunPreparationHandler());
        registerHandlerWithRestRoute(registry, "console_event_dispatch", "POST", "/ea-console/event", handler);
        registerHandlerWithRestRoute(registry, "console_query_dispatch", "POST", "/ea-console/query", handler);
        registerAuthenticatedHandler(registry, ConsoleServiceContracts.DITTOE_RESOURCE_DISCOVERY, handler);
        registerAuthenticatedHandler(registry, ConsoleServiceContracts.DITTOE_RESOURCE_FIELDS, handler);
        registerAuthenticatedHandler(registry, ConsoleServiceContracts.DITTOE_WIZARD_DRAFT_PREVIEW, handler);
        registerAuthenticatedHandler(registry, ConsoleServiceContracts.DITTOE_SETUP_STATUS, handler);
        registerHandler(registry, "connector.get_supported_servers_with_properties", handler);
        registerHandler(registry, "connector.get_customer_servers", handler);
        registerHandler(registry, "connector.get_server_strategies", handler);
        registerHandler(registry, "connector.get_protected_fields", handler);
        registerHandler(registry, "connector.get_default_strategy_for_customer_server", handler);
        registerHandler(registry, "connector.create_customer_server", handler);
        registerHandler(registry, "connector.update_customer_server", handler);
        registerHandler(registry, "connector.delete_customer_server", handler);
        registerHandler(registry, "EveryArrow.event_manager.project_connection_copy", handler);
        logger.info("[console] ConsoleDispatchHandler registered for event + query routes");
    }

    /**
     * Phase 3 — called by the engine during shutdown (reverse start order).
     *
     * <p>The Socket.IO servlet's own {@code destroy()} method (called by Jetty when
     * it stops) handles the JMS subscriber, TCP log server, and streaming service
     * teardown.  This plugin does not need to duplicate that work — just log.
     */
    @Override
    public void onStop() {
        ConsoleRealtimeRuntime runtime = realtimeRuntime;
        realtimeRuntime = null;
        if (runtime != null) {
            runtime.close();
        }
        logger.info("[console] Console realtime services stopped");
    }

    @Override
    public PluginHealthResult health(EnginePluginContext ctx) {
        PluginHealthResult.Builder builder = PluginHealthResult.builder(PLUGIN_ID);

        Engine resolvedEngine = ctx == null ? null : ctx.getService(Engine.class);
        if (resolvedEngine == null) {
            builder.down("engine", "Console plugin requires Engine in plugin context");
            return builder.build();
        }
        builder.up("engine", "Engine is available");

        ServiceRegistry registry = ctx.getService(ServiceRegistry.class);
        if (registry == null) {
            builder.down("service-registry", "Console plugin requires ServiceRegistry in plugin context");
            return builder.build();
        }
        builder.up("service-registry", "ServiceRegistry is available");

        verifyReadOnlyBackendCall(builder);
        return builder.build();
    }

    // -------------------------------------------------------------------------

    private void registerHandler(ServiceRegistry registry, String serviceType, ServiceCallHandler handler) {
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType(serviceType);
        def.setHandlerClass(handler.getClass().getName());
        registry.register(serviceType, handler, def);
    }

    private void registerAuthenticatedHandler(
            ServiceRegistry registry,
            String serviceType,
            ServiceCallHandler handler) {
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType(serviceType);
        def.setHandlerClass(handler.getClass().getName());
        ServiceCallDefinition.CallMeta call = new ServiceCallDefinition.CallMeta();
        call.applicationKey = "everyarrow-development";
        call.open = false;
        call.usagePurpose = com.everyarrow.eventengine.spi.model.UsagePurpose.AUTHORING;
        def.annotations.call = call;
        ServiceCallDefinition.SecuredMeta secured = new ServiceCallDefinition.SecuredMeta();
        secured.isPublic = false;
        def.setSecured(secured);
        registry.register(serviceType, handler, def);
    }

    private void registerHandlerWithRestRoute(ServiceRegistry registry, String serviceType,
                                              String method, String path, ServiceCallHandler handler) {
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType(serviceType);
        def.setHandlerClass(handler.getClass().getName());
        ServiceCallDefinition.CallMeta call = new ServiceCallDefinition.CallMeta();
        call.applicationKey = "everyarrow-development";
        call.open = false;
        call.usagePurpose = com.everyarrow.eventengine.spi.model.UsagePurpose.AUTHORING;
        def.annotations.call = call;
        ServiceCallDefinition.SecuredMeta secured = new ServiceCallDefinition.SecuredMeta();
        secured.isPublic = false;
        def.setSecured(secured);
        ServiceCallDefinition.MonitoredMeta monitored = new ServiceCallDefinition.MonitoredMeta();
        monitored.application = "everyarrow-development";
        monitored.system = "console";
        def.setMonitored(monitored);
        ServiceCallDefinition.RestRouteMeta route = new ServiceCallDefinition.RestRouteMeta();
        route.path = path;
        route.method = method;
        def.setRestRoute(route);
        def.setSource("plugin:everyarrow-console");
        registry.register(serviceType, handler, def);
    }

    /**
     * Registers a DB-backed service type with the engine's {@link ServiceRegistry}.
     * The type follows the convention {@code database.schema.function} so that
     * {@link GenericProcessHandler} routes it to the correct Postgres function.
     */
    private void registerDbServiceType(ServiceRegistry registry, String serviceType) {
        ServiceCallDefinition def = new ServiceCallDefinition();
        def.setServiceType(serviceType);
        def.setHandlerClass(GenericProcessHandler.class.getName());
        // These compatibility service types keep their historical namespace
        // prefixes (registry.*, connector.*, dittoe_swarm.*) even though the
        // new runtime stores them in the consolidated EveryArrow database.
        def.setSource("db:" + CONSOLIDATED_DB_NAME);
        def.setCategory("Database");
        registry.register(serviceType, new GenericProcessHandler(engine), def);
    }

    private void verifyReadOnlyBackendCall(PluginHealthResult.Builder builder) {
        try {
            verifySupportedServersReadable();
            builder.up("backend:" + HEALTH_SERVICE_TYPE, "Read-only console backend probe succeeded");
        } catch (Exception e) {
            builder.down("backend:" + HEALTH_SERVICE_TYPE, e.getMessage());
        }
    }

    private void verifySupportedServersReadable() throws Exception {
        try (Connection conn = ConnectionPool.getPostgresConnection();
             PreparedStatement ps = conn.prepareStatement("select 1 from connector.supported_servers limit 1");
             ResultSet ignored = ps.executeQuery()) {
            // A fresh installation may legitimately have no configured servers.
            // Executing the query successfully is the backend-readiness proof.
        }
    }

    /**
     * {@link ConsoleLogEmitter} implementation backed by the console runtime.
     */
    private static final class SocketIoConsoleLogEmitter implements ConsoleLogEmitter {
        private final LogEventDispatcher dispatcher;
        private final SocketIoService socketIoService;

        private SocketIoConsoleLogEmitter(
                LogEventDispatcher dispatcher,
                SocketIoService socketIoService) {
            this.dispatcher = dispatcher;
            this.socketIoService = socketIoService;
        }

        @Override
        public void emitLog(String pipelineExecutionId, String line) {
            // Dispatch with null group/orchestration context — listener filters by executionId
            dispatcher.dispatchLogEvent(null, null, null, pipelineExecutionId, line);
        }

        @Override
        public void emitStatus(String pipelineExecutionId, String status) {
            // Emit a status update; group-level fields use executionId as a correlation key
            socketIoService.emitPipelineStatusUpdate(
                    pipelineExecutionId, pipelineExecutionId, pipelineExecutionId, status);
        }
    }
}
