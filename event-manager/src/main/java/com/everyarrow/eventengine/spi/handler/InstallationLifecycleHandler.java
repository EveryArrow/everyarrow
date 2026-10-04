package com.everyarrow.eventengine.spi.handler;

/**
 * Trusted handler contract for installation registration/renewal/recovery control calls.
 * These calls consume no execution credits. Implement only on a dedicated lifecycle
 * handler; it does not bypass principal security or host installation authorization.
 * Caller names, parameters and metadata cannot assert this contract.
 */
public interface InstallationLifecycleHandler extends ServiceCallHandler { }
