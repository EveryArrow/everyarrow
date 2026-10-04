package com.everyarrow.eventengine.core.hooks;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;

/**
 * Opt-in hook phase for lifecycle tracking that must begin before lazy handler
 * resolution. Ordinary hooks remain in the handler-aware {@link ServiceHook#before(ServiceCall)} phase.
 */
public interface PreHandlerLifecycleHook {

    void beforeHandlerResolution(ServiceCall call) throws Exception;
}
