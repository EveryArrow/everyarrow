package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SecuredObjectsServiceTest {
    private static final String ACTOR="00000000-0000-4000-8000-000000000001";
    private static final String CUSTOMER="00000000-0000-4000-8000-000000000002";
    private static final String CONSOLE="00000000-0000-4000-8000-000000000003";

    @Test void acceptsOnlyTwoObjectClassesAndBoundedRequests() {
        JsonObject input = input();
        for (String type : Set.of("console-zone-item","registered-event")) {
            input.addProperty("objectClass",type);
            assertEquals(type,SecuredObjectsRequest.parse(input).objectClass());
        }
        input.addProperty("objectClass","connection");
        assertThrows(IllegalArgumentException.class,()->SecuredObjectsRequest.parse(input));
        input.remove("objectClass"); input.addProperty("limit",51);
        assertThrows(IllegalArgumentException.class,()->SecuredObjectsRequest.parse(input));
        input.addProperty("limit","25");
        assertThrows(IllegalArgumentException.class,()->SecuredObjectsRequest.parse(input));
        input.remove("limit"); input.addProperty("project_id","invalid");
        assertThrows(IllegalArgumentException.class,()->SecuredObjectsRequest.parse(input));
    }

    @Test void deniesMissingAuthenticationBeforeDatabaseAccess() {
        assertThrows(SecurityAccessDeniedException.class,()->SecuredObjectsService.authorize(null,null,SecuredObjectsRequest.parse(input())));
        SecurityContext context=new SecurityContext(); context.setPrincipalId(ACTOR);
        assertThrows(SecurityAccessDeniedException.class,()->SecuredObjectsService.authorize(null,context,SecuredObjectsRequest.parse(input())));
    }

    @Test void usesTrustedActorAndRequiresBothExistingSafeDecisions() throws Exception {
        JsonObject request=input(); request.addProperty("principal_id","forged"); request.addProperty("customer_id","forged");
        AtomicInteger policies=new AtomicInteger();
        assertEquals(CUSTOMER, SecuredObjectsService.authorize(connection(true,policies),actor(),SecuredObjectsRequest.parse(request)));
        assertEquals(2,policies.get());
        policies.set(0);
        assertThrows(SecurityAccessDeniedException.class,()->SecuredObjectsService.authorize(connection(false,policies),actor(),SecuredObjectsRequest.parse(request)));
        assertEquals(1,policies.get());
    }

    @Test void malformedPolicyResponsesNeverAuthorize() {
        for (String result : Set.of("null","{}","[]","{\"authorized\":\"true\"}","{\"authorized\":1}")) {
            assertFalse(SecuredObjectsService.authorized(JsonParser.parseString(result)));
        }
    }

    @Test void publicAndProtectedRegisteredObjectsDoNotDependOnCapabilityCatalogMembership() {
        ServiceCallDefinition definition=new ServiceCallDefinition(); definition.setServiceType("fixture.no_catalog_entry");
        assertEquals("capability",SecuredObjectsService.describe(definition,Set.of()).get("protection").getAsString());
        assertEquals("public",SecuredObjectsService.describe(definition,Set.of("fixture.no_catalog_entry")).get("protection").getAsString());
        ServiceCallDefinition.CallMeta call=new ServiceCallDefinition.CallMeta(); call.open=true;
        definition.getAnnotations().call=call;
        assertEquals("public",SecuredObjectsService.describe(definition,Set.of()).get("protection").getAsString());
    }

    @Test void distinguishesAuthorDeclarationFromOperatorOverride() {
        ServiceCallDefinition definition = new ServiceCallDefinition(); definition.setServiceType("fixture.inspect");
        assertTrue(SecuredObjectsService.describe(definition, Set.of()).get("basis").getAsString().contains("Protected by default"));
        assertTrue(SecuredObjectsService.describe(definition, Set.of("fixture.inspect")).get("basis").getAsString().contains("operator"));
        definition.getAnnotations().secured = new ServiceCallDefinition.SecuredMeta();
        definition.getAnnotations().secured.isPublic = true;
        assertTrue(SecuredObjectsService.describe(definition, Set.of()).get("basis").getAsString().contains("Explicit public declaration"));
    }

    private static JsonObject input() { JsonObject input=new JsonObject(); input.addProperty("console_id",CONSOLE); return input; }
    private static SecurityContext actor() { SecurityContext actor=new SecurityContext(); actor.setAuthenticated(true); actor.setPrincipalId(ACTOR); return actor; }
    private static Connection connection(boolean allowed,AtomicInteger policies) {
        return proxy(Connection.class,(object,method,args)->{
            assertEquals("prepareStatement",method.getName());
            boolean policy=((String)args[0]).contains("authorize_service_call");
            if(policy) policies.incrementAndGet();
            return proxy(PreparedStatement.class,(statement,operation,values)->{
                if(operation.getName().equals("setString")) {
                    if(policy) {
                        JsonObject envelope=JsonParser.parseString((String)values[1]).getAsJsonObject();
                        assertEquals(ACTOR,envelope.getAsJsonObject("credential").get("principal_id").getAsString());
                        assertEquals(CUSTOMER,envelope.get("customer_id_hint").getAsString());
                        assertEquals(CONSOLE,envelope.get("console_id").getAsString());
                        assertTrue(Set.of("everyarrow-platform.nav.security.applications","everyarrow-platform.nav.security.roles")
                                .contains(envelope.get("secured_item").getAsString()));
                    } else if((int)values[0]==1) assertEquals(ACTOR,values[1]);
                    return null;
                }
                return switch(operation.getName()) {
                    case "setQueryTimeout","close" -> null;
                    case "executeQuery" -> proxy(ResultSet.class,(result,access,unused)->switch(access.getName()) {
                        case "next" -> true;
                        case "getString" -> policy ? "{\"authorized\":"+allowed+"}" : CUSTOMER;
                        case "close" -> null;
                        default -> throw new UnsupportedOperationException(access.getName());
                    });
                    default -> throw new UnsupportedOperationException(operation.getName());
                };
            });
        });
    }
    private static <T> T proxy(Class<T> type,java.lang.reflect.InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler));
    }
}
