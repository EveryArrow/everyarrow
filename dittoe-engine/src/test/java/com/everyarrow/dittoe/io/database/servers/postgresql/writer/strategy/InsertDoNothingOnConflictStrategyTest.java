package com.everyarrow.dittoe.io.database.servers.postgresql.writer.strategy;

import com.everyarrow.dittoe.io.database.servers.postgresql.PostgreSQLServer;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import org.everyarrow.dittoe.schema.DataType;
import org.everyarrow.dittoe.schema.Field;
import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;
import com.everyarrow.dittoe.io.data.DataStoreInterface;
import com.everyarrow.dittoe.utility.Batch;
import com.everyarrow.dittoe.utility.Chunk;
import com.everyarrow.dittoe.utility.DataInsertionObserver;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.lang.reflect.InvocationTargetException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class InsertDoNothingOnConflictStrategyTest {

    @Test
    void skippedConflictRowsAreNotReportedAsWrites() throws Exception {
        var strategy = createStrategyWithConstraint("orders_id_key");
        strategy.init();
        var observer = new DataInsertionObserver();
        strategy.getWriter().addDataInsertionObserver(observer);
        var connection = mock(Connection.class);
        var statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeUpdate()).thenReturn(0);
        commitOneRow(strategy, connection);
        verify(connection).commit();
        assertEquals(0, observer.getRowsWritten());
    }

    @Test
    void failedCommitDoesNotEraseAnEarlierCommittedBatch() throws Exception {
        var strategy = createStrategyWithConstraint("orders_id_key");
        strategy.init();
        var observer = new DataInsertionObserver();
        strategy.getWriter().addDataInsertionObserver(observer);
        var connection = mock(Connection.class);
        var statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeUpdate()).thenReturn(1);
        doAnswer(invocation -> {
            assertEquals(0, observer.getRowsWritten(), "Notification must follow commit");
            return null;
        }).doThrow(new SQLException("commit failed")).when(connection).commit();
        commitOneRow(strategy, connection);
        var failure = assertThrows(InvocationTargetException.class, () -> commitOneRow(strategy, connection));
        assertTrue(failure.getCause() instanceof SQLException);
        assertEquals(1, observer.getRowsWritten());
    }

    private static void commitOneRow(InsertDoNothingOnConflictStrategy strategy, Connection connection) throws Exception {
        var data = mock(DataStoreInterface.class);
        when(data.isValid(0)).thenReturn(true);
        when(data.get(0)).thenReturn(Map.of());
        var method = InsertDoNothingOnConflictStrategy.class.getDeclaredMethod("executeBatchUpsert",
                Connection.class, DataStoreInterface.class, List.class, Batch.class, List.class);
        method.setAccessible(true);
        method.invoke(strategy, connection, data, List.of(), Batch.of(new Chunk(0, 0)),
                List.of(new Field("id", DataType.Integer)));
    }

    @Test
    void quotesMetadataControlledConflictConstraintName() throws Exception {
        String sql = buildOneRowInsert("orders_id_key\"; drop table users; --");

        assertTrue(sql.contains(
                " on conflict on constraint \"orders_id_key\"\"; drop table users; --\" do nothing"));
        assertFalse(sql.contains(" on conflict on constraint orders_id_key\"; drop table users; -- do nothing"));
    }

    @Test
    void rejectsBlankConflictConstraintName() throws ExecutionException {
        InsertDoNothingOnConflictStrategy strategy = createStrategyWithConstraint(" ");

        assertThrows(ExecutionException.class, strategy::init);
    }

    @SuppressWarnings("unchecked")
    private static String buildOneRowInsert(String constraintName) throws Exception {
        InsertDoNothingOnConflictStrategy strategy = createStrategyWithConstraint(constraintName);
        strategy.init();

        Class<?> builderClass = Class.forName(InsertDoNothingOnConflictStrategy.class.getName() + "$InsertStatementBuilder");
        Constructor<?> constructor = builderClass.getDeclaredConstructor(InsertDoNothingOnConflictStrategy.class, List.class);
        constructor.setAccessible(true);
        Object builder = constructor.newInstance(strategy, List.of(new Field("id", DataType.Integer)));

        Method getRows = builderClass.getDeclaredMethod("getRows");
        getRows.setAccessible(true);
        ((List<Integer>) getRows.invoke(builder)).add(0);

        Method build = builderClass.getDeclaredMethod("build");
        build.setAccessible(true);
        return (String) build.invoke(builder);
    }

    private static InsertDoNothingOnConflictStrategy createStrategyWithConstraint(String constraintName)
            throws ExecutionException {
        PostgreSQLServer server = new PostgreSQLServer(false);
        Resource resource = new Resource();
        resource.setResourceName("orders");
        resource.setResourceProperties(new HashMap<>(Map.of(
                "schema", "public",
                InsertDoNothingOnConflictStrategy.INSERT_CONFLICT_CONSTRAINT, constraintName
        )));
        server.setResource(resource);

        InsertDoNothingOnConflictStrategy strategy = new InsertDoNothingOnConflictStrategy();
        strategy.setWriter(server.getWriter());
        return strategy;
    }
}
