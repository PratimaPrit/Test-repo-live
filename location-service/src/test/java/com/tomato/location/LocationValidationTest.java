package com.tomato.location;
import com.tomato.common.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class LocationValidationTest {
 @Test void nullSessionIsRejectedBeforeAnyRedisWrite(){
  var redis=mock(StringRedisTemplate.class);var controller=new LocationController(redis);var request=new MockHttpServletRequest();
  String id=UUID.randomUUID().toString();request.setAttribute("actor",new Actor(id,"rider",true,null));
  var body=Json.map("lat",12.9,"lng",77.5,"session_id",null);
  assertEquals(400,assertThrows(ApiException.class,()->controller.ping(id,body,request)).status);verifyNoInteractions(redis);
 }
 @Test void invalidSearchCoordinatesAreRejected(){
  var redis=mock(StringRedisTemplate.class);var controller=new LocationController(redis);
  assertThrows(ApiException.class,()->controller.candidates(91,0,2,true));verifyNoInteractions(redis);
 }
}
