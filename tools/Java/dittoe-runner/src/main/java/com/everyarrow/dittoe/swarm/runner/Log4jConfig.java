package com.everyarrow.dittoe.swarm.runner;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.ConsoleAppender;
import org.apache.logging.log4j.core.config.ConfigurationFactory;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.builder.api.AppenderComponentBuilder;
import org.apache.logging.log4j.core.config.builder.api.ConfigurationBuilder;
import org.apache.logging.log4j.core.config.builder.api.LayoutComponentBuilder;
import org.apache.logging.log4j.core.config.builder.api.RootLoggerComponentBuilder;
import org.apache.logging.log4j.core.config.builder.impl.BuiltConfiguration;
import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;

/**
 * Unified Log4j2 configuration for pipeline-scoped logging with RoutingAppender
 * to support concurrent pipelines writing to separate files.
 */
public class Log4jConfig {

        private static final Logger logger = LogManager.getLogger(Log4jConfig.class);

        private static boolean initialized = false;

        public static synchronized void initialize() {
                if (initialized)
                        return;

                ConfigurationBuilder<BuiltConfiguration> builder = ConfigurationFactory.newConfigurationBuilder();

                builder.setConfigurationName("PipelineLogConfig");
                builder.setStatusLevel(Level.WARN);

                // ---------------------------
                // Layouts
                // ---------------------------
                String pattern = "[%d{dd MMM yyyy HH:mm:ss.SSS} - %rms] [%t] [%p] [%c:%L]: %m%n";
                LayoutComponentBuilder textLayout = builder.newLayout("PatternLayout")
                                .addAttribute("pattern", pattern);

                // ---------------------------
                // Console Appender
                // ---------------------------
                AppenderComponentBuilder console = builder
                                .newAppender("CONSOLE", "Console")
                                .addAttribute("target", ConsoleAppender.Target.SYSTEM_OUT)
                                .add(textLayout);
                builder.add(console);

                // ---------------------------
                // Routing Appender for SUCCESS logs
                // ---------------------------
                // We use a RoutingAppender to dynamically create a FileAppender for each unique
                // logDirectory
                AppenderComponentBuilder routingSuccess = builder.newAppender("RoutingSuccess", "Routing");

                // The pattern is essentially the cache key. ${ctx:logDirectory} ensures a new
                // appender per dir.
                // using $${ctx:logDirectory} to enforce deferred evaluation
                // Use generic components since newRoutes/newRoute might not be available in
                // this version of the API
                // Pattern: <Routes pattern="$${ctx:logDirectory}">
                var routesSuccess = builder.newComponent("Routes")
                                .addAttribute("pattern", "$${ctx:logDirectory}");

                routingSuccess.add(builder.newFilter(
                                "PipelineContextFilter",
                                Filter.Result.NEUTRAL,
                                Filter.Result.DENY));

                var routeSuccess = builder.newComponent("Route"); // Default route

                // Define the appender template inside the route
                AppenderComponentBuilder fileSuccess = builder.newAppender("SuccessFile-${ctx:logDirectory}", "File")
                                .addAttribute("fileName", "${ctx:logDirectory}/dittoe-engine.log")
                                .addAttribute("append", false) // New file for each run/executionId (since dir is
                                                               // unique)
                                .add(textLayout);

                // Add filter to the file appender
                fileSuccess.add(builder.newFilter("ThresholdFilter", Filter.Result.DENY, Filter.Result.NEUTRAL)
                                .addAttribute("level", Level.WARN));

                routeSuccess.addComponent(fileSuccess);
                routesSuccess.addComponent(routeSuccess);
                routingSuccess.addComponent(routesSuccess);

                builder.add(routingSuccess);

                // ---------------------------
                // Routing Appender for ERROR logs
                // ---------------------------
                AppenderComponentBuilder routingError = builder.newAppender("RoutingError", "Routing");

                var routesError = builder.newComponent("Routes")
                                .addAttribute("pattern", "$${ctx:logDirectory}");

                routingError.add(builder.newFilter(
                                "PipelineContextFilter",
                                Filter.Result.NEUTRAL,
                                Filter.Result.DENY));

                var routeError = builder.newComponent("Route");

                AppenderComponentBuilder fileError = builder.newAppender("ErrorFile-${ctx:logDirectory}", "File")
                                .addAttribute("fileName", "${ctx:logDirectory}/dittoe-engine.error.log")
                                .addAttribute("append", false)
                                .add(textLayout);

                fileError.add(builder.newFilter("ThresholdFilter", Filter.Result.ACCEPT, Filter.Result.DENY)
                                .addAttribute("level", Level.WARN));

                routeError.addComponent(fileError);
                routesError.addComponent(routeError);
                routingError.addComponent(routesError);

                builder.add(routingError);

                // ---------------------------
                // WebSocket/Socket appender (Unchanged, just uses Context)
                // ---------------------------
                LayoutComponentBuilder jsonLayout = builder.newLayout("JsonLayout")
                                .addAttribute("compact", true)
                                .addAttribute("eventEol", true)
                                .addAttribute("includeStacktrace", false)
                                .addAttribute("properties", true)
                                .addComponent(builder.newComponent("KeyValuePair")
                                                .addAttribute("key", "pipelineMetadataId")
                                                .addAttribute("value", "${ctx:pipelineMetadataId}"))
                                .addComponent(builder.newComponent("KeyValuePair")
                                                .addAttribute("key", "pipelineExecutionId")
                                                .addAttribute("value", "${ctx:pipelineExecutionId}"))
                                .addComponent(builder.newComponent("KeyValuePair")
                                                .addAttribute("key", "groupExecutionId")
                                                .addAttribute("value", "${ctx:groupExecutionId}"))
                                .addComponent(builder.newComponent("KeyValuePair")
                                                .addAttribute("key", "orchestrationId")
                                                .addAttribute("value", "${ctx:orchestrationId}"))
                                .addComponent(builder.newComponent("KeyValuePair").addAttribute("key", "customerId")
                                                .addAttribute("value", "${ctx:customerId}"));

                String socketHost = ConfigUtils.getConfig().getConsoleSocketAddress();
                String socketPort = com.everyarrow.utilities.environment.Environment.getInstance().get("CONSOLE_SERVICE_LOG_PORT", "4560");
                boolean hasConsoleSocket = socketHost != null && !socketHost.isBlank();

                if (hasConsoleSocket) {
                        AppenderComponentBuilder socket = builder
                                        .newAppender("CONSOLE_SOCKET", "Socket")
                                        .addAttribute("host", socketHost)
                                        .addAttribute("port", socketPort)
                                        .addAttribute("protocol", "TCP")
                                        .addAttribute("reconnectionDelayMillis", "5000")
                                        .addAttribute("ignoreExceptions", true)
                                        .addAttribute("immediateFlush", true)
                                        .add(jsonLayout);

                        builder.add(socket);
                }

                // ---------------------------
                // Loggers
                // ---------------------------
                builder.add(builder.newLogger("com.zaxxer.hikari", Level.INFO));
                builder.add(builder.newLogger("net.snowflake.client", Level.INFO));
                builder.add(builder.newLogger("io.grpc.netty", Level.INFO));
                builder.add(builder.newLogger("software.amazon.awssdk", Level.INFO));
                builder.add(builder.newLogger("org.apache.http", Level.INFO));

                RootLoggerComponentBuilder root = builder.newRootLogger(Level.INFO);
                root.add(builder.newAppenderRef("CONSOLE"));
                root.add(builder.newAppenderRef("RoutingSuccess"));
                root.add(builder.newAppenderRef("RoutingError"));
                if (hasConsoleSocket) {
                        root.add(builder.newAppenderRef("CONSOLE_SOCKET"));
                }
                builder.add(root);

                Configurator.reconfigure(builder.build());
                requireRuntimeAppenders(hasConsoleSocket);
                if (!hasConsoleSocket) {
                        logger.warn("Console socket host is blank; disabling socket log streaming");
                }
                initialized = true;
        }

        private static void requireRuntimeAppenders(boolean hasConsoleSocket) {
                LoggerContext context = (LoggerContext) LogManager.getContext(false);
                org.apache.logging.log4j.core.config.Configuration configuration = context.getConfiguration();
                requireAppender(configuration, "CONSOLE");
                requireAppender(configuration, "RoutingSuccess");
                requireAppender(configuration, "RoutingError");
                if (hasConsoleSocket) {
                        requireAppender(configuration, "CONSOLE_SOCKET");
                }
        }

        private static void requireAppender(
                        org.apache.logging.log4j.core.config.Configuration configuration,
                        String appenderName) {
                if (configuration.getAppender(appenderName) == null) {
                        throw new IllegalStateException(
                                        "DITTOE Runner logging configuration did not create required appender "
                                                        + appenderName
                                                        + ". Verify the shaded JAR preserves Log4j plugin metadata.");
                }
        }

        /**
         * Package-private: resets the initialized flag so tests can
         * re-run initialize() with a fresh configuration.
         */
        static void resetForTesting() {
                initialized = false;
        }
}
