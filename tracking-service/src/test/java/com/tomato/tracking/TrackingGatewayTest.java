package com.tomato.tracking;
import com.tomato.common.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.*;
import org.springframework.web.socket.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class TrackingGatewayTest {
 @Test void ticketConsumptionIsSingleUseAndChecksOrderOwnership(){
  var client=mock(InternalClient.class);var redis=mock(StringRedisTemplate.class);
  @SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);when(redis.opsForValue()).thenReturn(values);
  String id=UUID.randomUUID().toString(),ticket="ticket-value";
  var record=Json.map("actor_id","customer","role","customer","evaluation",true,"order_id",id,"expires",Instant.now().plusSeconds(60).getEpochSecond());
  when(values.getAndDelete("ws:ticket:"+TrackingGateway.hash(ticket))).thenReturn(Json.write(record),(String)null);
  when(client.get("fulfillment","/internal/orders/"+id)).thenReturn(Json.map("customer_id","customer","evaluation",true));
  var gateway=new TrackingGateway(client,redis,null);
  try{assertEquals(id,gateway.consume(ticket).get("order"));assertEquals("INVALID_TICKET",assertThrows(ApiException.class,()->gateway.consume(ticket)).code);}
  finally{gateway.shutdown();}
 }
 @Test void anotherCustomersOrderCannotGetATicket(){
  var client=mock(InternalClient.class);var redis=mock(StringRedisTemplate.class);String id=UUID.randomUUID().toString();
  when(client.get("fulfillment","/internal/orders/"+id)).thenReturn(Json.map("customer_id","other","evaluation",true));
  var gateway=new TrackingGateway(client,redis,null);
  try{assertThrows(ApiException.class,()->gateway.ticket(id,new Actor("customer","customer",true,null)));verifyNoInteractions(redis);}finally{gateway.shutdown();}
 }
 @Test void subscriptionEmitsAuthorizedSnapshotAndEta()throws Exception{
  var client=mock(InternalClient.class);var socket=mock(WebSocketSession.class);String id=UUID.randomUUID().toString();
  when(socket.getId()).thenReturn("socket");when(socket.isOpen()).thenReturn(true);
  when(socket.getAttributes()).thenReturn(Json.map("actor",new Actor("customer","customer",true,null),"order",id,"expires",Instant.now().plusSeconds(60).getEpochSecond()));
  when(client.get("fulfillment","/internal/orders/"+id+"/tracking")).thenReturn(Json.map("customer_id","customer","evaluation",true,"status","READY","version",1,"rider_id","rider","eta_seconds",123,"eta_method","DISTANCE_ESTIMATE"));
  var events=new CopyOnWriteArrayList<Map<String,Object>>();var sent=new CountDownLatch(2);
  doAnswer(call->{var message=call.getArgument(0);if(message instanceof TextMessage text){events.add(Json.read(text.getPayload()));sent.countDown();}return null;}).when(socket).sendMessage(any());
  var gateway=new TrackingGateway(client,mock(StringRedisTemplate.class),null);
  try{gateway.afterConnectionEstablished(socket);gateway.handleTextMessage(socket,new TextMessage(Json.write(Json.map("type","subscribe","order_id",id))));gateway.refresh();assertTrue(sent.await(5,TimeUnit.SECONDS));assertEquals("snapshot",events.get(0).get("type"));assertEquals("eta",events.get(1).get("type"));assertEquals(123,Json.object(events.get(1).get("data")).get("eta_seconds"));}
  finally{gateway.shutdown();}
 }
 @Test void eachInstanceHasItsOwnQueueWithoutDeprecatedBrokerArguments(){
  var config=new TrackingConfiguration(null,"http://localhost:8080");var first=config.trackingQueue();var second=config.trackingQueue();
  assertNotEquals(first.getName(),second.getName());assertFalse(first.isDurable());assertTrue(first.isExclusive());assertTrue(first.isAutoDelete());
  assertFalse(first.getArguments().containsKey("x-queue-master-locator"));
 }
}
