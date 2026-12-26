package com.tomato.common;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ValidationTest {
 @Test void nullAndWrongTypesAreClientErrors(){
  var body=new HashMap<String,Object>();body.put("session_id",null);
  assertEquals(400,assertThrows(ApiException.class,()->Json.optionalText(body,"session_id","",128)).status);
  assertThrows(ApiException.class,()->Json.bool(Map.of("available","yes"),"available",true));
  assertThrows(ApiException.class,()->Json.read("null"));
  assertThrows(ApiException.class,()->Json.integer(Map.of("quantity",1.5),"quantity",1,1,20));
 }
 @Test void errorsNameTheFieldAtFault(){
  assertEquals("restaurant_id",assertThrows(ApiException.class,()->Json.id(Map.of("restaurant_id","nope"),"restaurant_id")).field);
  assertEquals("delivery_location",assertThrows(ApiException.class,()->Json.object(Map.of(),"delivery_location")).field);
  assertEquals("total",assertThrows(ApiException.class,()->Money.paise(Map.of("total",-5),"total")).field);
 }
 @Test void forwardedAddressIsAcceptedOnlyFromConfiguredProxy(){
  var request=new MockHttpServletRequest();request.setRemoteAddr("192.0.2.10");request.addHeader("X-Real-IP","198.51.100.42");
  assertEquals("192.0.2.10",ClientAddress.resolve(request,"127.0.0.1"));
  assertEquals("198.51.100.42",ClientAddress.resolve(request,"192.0.2.10"));
  request.removeHeader("X-Real-IP");request.addHeader("X-Real-IP","spoofed.example");
  assertEquals("192.0.2.10",ClientAddress.resolve(request,"192.0.2.10"));
 }
 @Test void ownershipAndEnvironmentAreEnforced(){
  var a=new Actor("customer","customer",false,null);
  a.order(Json.map("customer_id","customer","evaluation",false));
  assertThrows(ApiException.class,()->a.order(Json.map("customer_id","other","evaluation",false)));
  assertThrows(ApiException.class,()->a.order(Json.map("customer_id","customer","evaluation",true)));
  assertThrows(ApiException.class,()->a.require("admin"));
 }
 @Test void issuedTokensHaveExpectedRolesAndAudience(){
  var tokens=new Tokens("actor-key-for-testing-at-least-32-characters","internal-key-for-testing-at-least-32-characters");
  for(String role:List.of("customer","restaurant","rider","admin"))assertEquals(role,tokens.verify(tokens.actor("id",role,false,60),false,"tomato-api").getClaimAsString("role"));
  assertThrows(Exception.class,()->tokens.verify(tokens.internal("identity","fulfillment"),false,"tomato-api"));
 }
}
