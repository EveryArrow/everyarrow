package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.*;
import static org.junit.jupiter.api.Assertions.*;

class ConsoleZoneItemAccessServiceTest {
    @Test void unauthorizedChangesFailBeforeOpeningDatabase() {
        JsonObject input=new JsonObject(); input.addProperty("protectionMode","public");
        assertThrows(SecurityAccessDeniedException.class,()->new ConsoleZoneItemAccessService().execute(null,input,true));
        SecurityContext actor=new SecurityContext(); actor.setPrincipalId("00000000-0000-4000-8000-000000000001");
        assertThrows(SecurityAccessDeniedException.class,()->new ConsoleZoneItemAccessService().execute(actor,input,true));
    }

    @Test void administratorPolicyUsesTrustedActorAndStrictBoolean() throws Exception {
        SecurityContext actor=new SecurityContext(); actor.setAuthenticated(true);
        actor.setPrincipalId("00000000-0000-4000-8000-000000000001");
        for(String response:new String[]{"{}","null","{\"authorized\":false}","{\"authorized\":\"true\"}"})
            assertThrows(SecurityAccessDeniedException.class,()->ConsoleZoneItemAccessService.requireAdministrator(connection(response,actor),actor));
        ConsoleZoneItemAccessService.requireAdministrator(connection("{\"authorized\":true}",actor),actor);
    }
    private static Connection connection(String response,SecurityContext actor) {
        return proxy(Connection.class,(object,method,args)->{
            assertEquals("prepareStatement",method.getName());
            assertEquals("SELECT app_security.check_everyarrow_admin_access(?::json)",args[0]);
            return proxy(PreparedStatement.class,(statement,operation,values)->{
                if(operation.getName().equals("setString"))
                    assertEquals(actor.getPrincipalId(),JsonParser.parseString((String)values[1]).getAsJsonObject().get("principal_id").getAsString());
                if(operation.getName().equals("executeQuery")) return proxy(ResultSet.class,(result,read,parameters)->switch(read.getName()) {
                    case "next" -> true;
                    case "getString" -> response;
                    default -> null;
                });
                return null;
            });
        });
    }
    @SuppressWarnings("unchecked")
    private static <T>T proxy(Class<T> type,java.lang.reflect.InvocationHandler handler) {
        return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler);
    }
}
