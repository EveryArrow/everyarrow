package com.everyarrow.eventengine.plugins.healthmonitor;

import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.eventengine.spi.plugin.EnginePluginContext;
import com.everyarrow.eventengine.spi.plugin.PluginHealthResult;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PluginHealthMonitorPluginTest {

    @Test
    void healthReturnsUpWhenOptionalSlackWebhookIsMissing() {
        PluginHealthMonitorPlugin plugin = new PluginHealthMonitorPlugin();
        TestContext ctx = new TestContext();
        ctx.registerService(Engine.class, new Engine(new File("target/test-plugin-root-missing")));

        PluginHealthResult result = plugin.health(ctx);

        assertEquals(PluginHealthResult.Status.UP, result.getStatus());
    }

    @Test
    void healthReturnsUpWhenSchedulerStartsCleanly() {
        PluginHealthMonitorPlugin plugin = new PluginHealthMonitorPlugin(
                Clock.fixed(Instant.parse("2026-06-30T10:00:00Z"), ZoneOffset.UTC)) {
            @Override
            PluginHealthSlackNotifier createNotifier(String webhookUrl) {
                return text -> { };
            }
        };

        TestContext ctx = new TestContext();
        ctx.put(PluginHealthMonitorPlugin.SLACK_WEBHOOK_URL_CONFIG, "https://hooks.slack.test/services/demo");
        ctx.put(PluginHealthMonitorPlugin.STARTUP_GRACE_SECONDS_CONFIG, "3600");
        ctx.registerService(Engine.class, new Engine(new File("target/test-plugin-root-started")));

        try {
            plugin.onStart(ctx);
            PluginHealthResult result = plugin.health(ctx);
            assertEquals(PluginHealthResult.Status.UP, result.getStatus());
        } finally {
            plugin.onStop();
        }
    }

    private static final class TestContext implements EnginePluginContext {
        private final Map<String, String> config = new HashMap<>();
        private final Map<Class<?>, Object> services = new HashMap<>();

        void put(String key, String value) {
            config.put(key, value);
        }

        @Override
        public String get(String key) {
            return config.get(key);
        }

        @Override
        public String get(String key, String defaultValue) {
            return config.getOrDefault(key, defaultValue);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getService(Class<T> serviceType) {
            return (T) services.get(serviceType);
        }

        @Override
        public <T> void registerService(Class<T> type, T impl) {
            services.put(type, impl);
        }
    }
}
