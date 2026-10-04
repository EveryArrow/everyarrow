package com.everyarrow.eventengine.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.everyarrow.eventengine.core.hooks.HookManager;
import com.everyarrow.eventengine.core.hooks.PreHandlerLifecycleHook;
import com.everyarrow.eventengine.core.hooks.ServiceHook;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.model.ServiceCallResponse;

class ServiceCallPipelineFailureTest {

    @TempDir
    Path tempDirectory;

    @Test
    void reportsTheConcreteCauseBehindReflectionFailures() {
        InvocationTargetException reflectionFailure = new InvocationTargetException(
                new IllegalStateException("OpenAI configuration is unavailable"));

        assertEquals(
                "IllegalStateException: OpenAI configuration is unavailable",
                ServiceCallPipeline.safeMessage(reflectionFailure));
    }

    @Test
    void redactsSensitiveValuesFromTheConcreteCause() {
        InvocationTargetException reflectionFailure = new InvocationTargetException(
                new IllegalStateException("api_key=do-not-log"));

        assertEquals(
                "IllegalStateException: api_key=[REDACTED]",
                ServiceCallPipeline.safeMessage(reflectionFailure));
    }

    @Test
    void startsAndFailsLifecycleAroundHandlerResolutionFailure() throws Exception {
        Engine engine = com.everyarrow.eventengine.core.credits.TestCreditSupport.engine(tempDirectory.toFile());
        HookManager hooks = new HookManager(engine);
        RecordingLifecycleHook lifecycle = new RecordingLifecycleHook();
        hooks.register(lifecycle);
        ServiceCallPipeline pipeline = new ServiceCallPipeline(
                engine,
                engine.getRegistry(),
                hooks,
                engine.getPluginManager(),
                serviceType -> {
                    throw new IllegalStateException("handler constructor failed");
                });
        ServiceCall call = new ServiceCall(engine);
        call.setType("marketing_outbound.jobsearch.upwork.page_pulse");

        ServiceCallResponse response = pipeline.execute(call);

        assertEquals(500, response.getHttpStatus());
        assertTrue(lifecycle.started);
        assertTrue(lifecycle.failed);
        assertEquals("handler constructor failed", lifecycle.failure.getMessage());
        assertEquals("FAILED", call.getMetadata("execution.status"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"22023,400,false", "42P01,500,true"})
    void classifiesInvalidParametersWithoutExposingDatabaseDiagnostics(String sqlState, int status, boolean retryable) throws Exception {
        Engine engine = com.everyarrow.eventengine.core.credits.TestCreditSupport.engine(tempDirectory.toFile());
        HookManager hooks = new HookManager(engine);
        RecordingLifecycleHook lifecycle = new RecordingLifecycleHook();
        hooks.register(lifecycle);
        var databaseFailure = new java.sql.SQLException("private database diagnostic", sqlState);
        var wrapped = new IllegalStateException("database call failed", databaseFailure);
        var pipeline = new ServiceCallPipeline(engine, engine.getRegistry(), hooks,
                engine.getPluginManager(), serviceType -> { throw wrapped; });
        ServiceCall call = new ServiceCall(engine);
        call.setType("tests.invalid.database.parameter");
        var response = pipeline.execute(call);
        assertEquals(status, response.getHttpStatus());
        assertEquals(retryable, call.getMetadata("execution.retryable"));
        org.junit.jupiter.api.Assertions.assertSame(wrapped, lifecycle.failure);
        org.junit.jupiter.api.Assertions.assertSame(databaseFailure, lifecycle.failure.getCause());
        org.junit.jupiter.api.Assertions.assertFalse(response.getBody().toString().contains("private database diagnostic"));
    }

    private static final class RecordingLifecycleHook implements ServiceHook, PreHandlerLifecycleHook {
        private boolean started;
        private boolean failed;
        private Exception failure;

        @Override
        public void beforeHandlerResolution(ServiceCall call) {
            started = true;
        }

        @Override
        public void before(ServiceCall call) {
        }

        @Override
        public void after(ServiceCall call, Object result) {
        }

        @Override
        public void onException(ServiceCall call, Exception ex) {
            failed = true;
            failure = ex;
        }
    }
}
