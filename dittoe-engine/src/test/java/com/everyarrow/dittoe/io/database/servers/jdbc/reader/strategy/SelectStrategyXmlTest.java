package com.everyarrow.dittoe.io.database.servers.jdbc.reader.strategy;

import org.everyarrow.dittoe.schema.DataType;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SelectStrategyXmlTest {
    @Test
    void extractsXmlTextWithoutParsingOrDriverObjectConversion() throws Exception {
        String xml = "<document attr=\"a&amp;b\">  text\n</document>";
        assertEquals(xml, SelectStrategy.getValue(resultReturning(xml), "Document", DataType.XML));
        assertNull(SelectStrategy.getValue(resultReturning(null), "Document", DataType.XML));
    }

    private static ResultSet resultReturning(String value) {
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("getString") && "Document".equals(arguments[0])) {
                        return value;
                    }
                    throw new AssertionError("Unexpected JDBC call: " + method.getName());
                });
    }
}
