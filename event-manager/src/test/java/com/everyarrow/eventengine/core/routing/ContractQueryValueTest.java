package com.everyarrow.eventengine.core.routing;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ContractQueryValueTest {
    @Test void convertsDeclaredScalarsAndRejectsWrongTypes() throws Exception {
        var integer = JsonParser.parseString("{\"type\":[\"integer\",\"null\"]}").getAsJsonObject();
        assertEquals("7", ContractQueryValue.decode(List.of("7"), integer).toString());
        assertThrows(ServiceCallFactory.InvalidQueryParameterException.class,
                () -> ContractQueryValue.decode(List.of("1e1000000"), integer));
        for (String invalid : List.of("1.5", "false", "null", "\"7\"", "not-a-number")) {
            assertThrows(ServiceCallFactory.InvalidQueryParameterException.class,
                    () -> ContractQueryValue.decode(List.of(invalid), integer));
        }
        assertThrows(ServiceCallFactory.InvalidQueryParameterException.class,
                () -> ContractQueryValue.decode(List.of("1", "2"), integer));
        var bool = JsonParser.parseString("{\"type\":\"boolean\"}").getAsJsonObject();
        assertEquals("false", ContractQueryValue.decode(List.of("false"), bool).toString());
        assertThrows(ServiceCallFactory.InvalidQueryParameterException.class,
                () -> ContractQueryValue.decode(List.of("1"), bool));
    }
    @Test void preservesArrayIdentityAndScalarCompatibility() throws Exception {
        var schema = JsonParser.parseString("{\"type\":\"array\",\"items\":{\"type\":\"integer\"}}").getAsJsonObject();
        assertEquals("[7]", ContractQueryValue.decode(List.of("7"), schema).toString());
        assertEquals("[]", ContractQueryValue.decode(List.of(), schema).toString());
        assertEquals("[]", ContractQueryValue.decode(List.of("[]"), schema).toString());
        assertEquals("[7,8]", ContractQueryValue.decode(List.of("[7,8]"), schema).toString());
        assertEquals("[7,8]", ContractQueryValue.decode(List.of("7", "8"), schema).toString());
        assertEquals("\"false\"", ContractQueryValue.decode(List.of("false"), null).toString());
    }

    @Test void decodesOnlyDeclaredObjectsAndRejectsMalformedJson() throws Exception {
        var schema = JsonParser.parseString("{\"type\":\"array\",\"items\":{\"type\":\"object\"}}").getAsJsonObject();
        assertEquals("[{\"a\":7,\"b\":\"x&y\"}]",
                ContractQueryValue.decode(List.of("{\"a\":7,\"b\":\"x&y\"}"), schema).toString());
        for (String invalid : List.of("null", "[", "{a:7}", "{\"a\":7} trailing")) {
            assertThrows(ServiceCallFactory.InvalidQueryParameterException.class,
                    () -> ContractQueryValue.decode(List.of(invalid), schema));
        }
        assertTrue(ContractQueryValue.decode(List.of("{\"a\":7}"), null).isJsonPrimitive());
    }
}
