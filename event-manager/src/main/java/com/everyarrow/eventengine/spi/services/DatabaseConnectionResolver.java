package com.everyarrow.eventengine.spi.services;

import java.sql.Connection;
import java.sql.SQLException;

/** Resolves a trusted registry reference; the caller closes the returned connection. */
@FunctionalInterface
public interface DatabaseConnectionResolver {
    Connection open(String reference, String expectedDatabase) throws SQLException;
}
