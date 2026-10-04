package com.everyarrow.dittoe.io.database.servers.postgresql;

import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.sql.*;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PostgreSQLFieldDiscoveryTest {
    @Test void filtersRequestedTableWithParametersAndPreservesColumnOrder() throws Exception {
        PostgreSQLServer server = spy(new PostgreSQLServer(true));
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet rows = mock(ResultSet.class);
        doReturn(connection).when(server).getConnection();
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(rows);
        Resource resource = new Resource();
        resource.setResourceName("Order's");
        resource.setResourceProperties(Map.of("schema", "Sales"));
        server.getResourcesFields(List.of(resource));
        var query = ArgumentCaptor.forClass(String.class);
        verify(connection).prepareStatement(query.capture());
        assertTrue(query.getValue().contains("table_name IN (?)"));
        assertTrue(query.getValue().contains("ORDER BY table_name, ordinal_position"));
        assertFalse(query.getValue().contains("Order's"));
        verify(statement).setString(1, "Sales");
        verify(statement).setString(2, "Order's");
        verify(connection).close();
    }
}
