package com.tomato.tracking;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.*;
import org.springframework.scheduling.annotation.Scheduled;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class TrackingGateway extends TextWebSocketHandler {
 private final InternalClient client;private final StringRedisTemplate redis;private final Tokens tokens;
 private final Map<String,Connection> connections=new ConcurrentHashMap<>();private final ExecutorService executor=Executors.newVirtualThreadPerTaskExecutor();private final Semaphore permits=new Semaphore(50);
 static class Connection {final WebSocketSession socket;final Actor actor;final String order;final long expires;final AtomicBoolean busy=new AtomicBoolean();volatile boolean subscribed=false,dirty=true;volatile String rider;volatile long version=-1,lastRefresh=0,lastPong=System.currentTimeMillis(),lastPing=0;Connection(WebSocketSession s){socket=new ConcurrentWebSocketSessionDecorator(s,5000,65536);actor=(Actor)s.getAttributes().get("actor");order=(String)s.getAttributes().get("order");expires=(long)s.getAttributes().get("expires");}}
 public TrackingGateway(InternalClient client,StringRedisTemplate redis,Tokens tokens){this.client=client;this.redis=redis;this.tokens=tokens;}
 public Map<String,Object> ticket(String id,Actor a){a.require("customer","restaurant","rider","admin");Json.id(id);a.order(client.get("fulfillment","/internal/orders/"+id));long expires=tokens.verify(a.token(),false,"tomato-api").getExpiresAt().getEpochSecond();byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);String value=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);redis.opsForValue().set("ws:ticket:"+hash(value),Json.write(Json.map("actor_id",a.id(),"role",a.role(),"evaluation",a.evaluation(),"order_id",id,"expires",expires)),Duration.ofSeconds(60));return Json.map("ticket",value,"expires_in",60);}
 static String hash(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 public Map<String,Object> consume(String ticket){ApiException.require(ticket!=null&&ticket.length()<200,401,"INVALID_TICKET","A tracking ticket is required.");String raw=redis.opsForValue().getAndDelete("ws:ticket:"+hash(ticket));ApiException.require(raw!=null,401,"INVALID_TICKET","Tracking ticket is expired or used.");var t=Json.read(raw);long expiry=((Number)t.get("expires")).longValue();ApiException.require(expiry>Instant.now().getEpochSecond(),401,"TOKEN_EXPIRED","Access token expired.");var actor=new Actor(Json.str(t.get("actor_id")),Json.str(t.get("role")),Boolean.TRUE.equals(t.get("evaluation")),null);actor.order(client.get("fulfillment","/internal/orders/"+t.get("order_id")));return Json.map("actor",actor,"order",t.get("order_id"),"expires",expiry);}
 @Override public void afterConnectionEstablished(WebSocketSession socket){socket.setTextMessageSizeLimit(2048);connections.put(socket.getId(),new Connection(socket));}
 @Override protected void handleTextMessage(WebSocketSession socket,TextMessage message)throws Exception{var c=connections.get(socket.getId());try{var body=Json.read(message.getPayload());if("pong".equals(body.get("type"))){c.lastPong=System.currentTimeMillis();return;}ApiException.require("subscribe".equals(body.get("type"))&&c.order.equals(body.get("order_id")),403,"FORBIDDEN","Ticket is bound to one order.");c.subscribed=true;c.dirty=true;c.lastRefresh=0;}catch(ApiException e){socket.close(CloseStatus.POLICY_VIOLATION);}}
 @Override protected void handlePongMessage(WebSocketSession socket,PongMessage message){var c=connections.get(socket.getId());if(c!=null)c.lastPong=System.currentTimeMillis();}
 @Override public void afterConnectionClosed(WebSocketSession socket,CloseStatus status){connections.remove(socket.getId());}
 @Override public void handleTransportError(WebSocketSession socket,Throwable error)throws Exception{connections.remove(socket.getId());socket.close(CloseStatus.SERVER_ERROR);}
 public void statusChanged(String order){connections.values().stream().filter(c->order.equals(c.order)).forEach(c->c.dirty=true);}
 public void locationChanged(String rider){connections.values().stream().filter(c->rider.equals(c.rider)).forEach(c->c.dirty=true);}
 @Scheduled(fixedDelay=250) void refresh(){long now=System.currentTimeMillis();for(var c:connections.values()){
  if(c.expires<=now/1000||now-c.lastPong>45000){close(c,CloseStatus.POLICY_VIOLATION);continue;}
  if(!c.subscribed||!(c.dirty||now-c.lastRefresh>=30000)||!c.busy.compareAndSet(false,true))continue;
  if(!permits.tryAcquire()){c.busy.set(false);continue;}
  c.dirty=false;executor.submit(()->{try{var data=client.get("fulfillment","/internal/orders/"+c.order+"/tracking");c.actor.order(data);long version=((Number)data.get("version")).longValue();if(version<c.version)return;String type=c.version<0?"snapshot":version>c.version?"status":"rider_location";c.version=version;c.rider=Json.str(data.get("rider_id"));c.lastRefresh=System.currentTimeMillis();send(c,type,data);send(c,"eta",Json.map("eta_seconds",data.get("eta_seconds"),"eta_method",data.get("eta_method"),"as_of",data.get("as_of")));}catch(ApiException e){if(e.status==403||e.status==404)close(c,CloseStatus.POLICY_VIOLATION);else try{send(c,"error",Json.map("code","SNAPSHOT_UNAVAILABLE","retryable",true));}catch(Exception ignored){}c.lastRefresh=System.currentTimeMillis();}catch(Exception e){close(c,CloseStatus.SERVER_ERROR);}finally{c.busy.set(false);permits.release();}});
 }}
 @Scheduled(fixedDelay=15000) void heartbeat(){for(var c:connections.values()){try{c.socket.sendMessage(new PingMessage());send(c,"heartbeat",Json.map("server_time",Instant.now().toString()));}catch(Exception e){close(c,CloseStatus.SERVER_ERROR);}}}
 private void send(Connection c,String type,Object data)throws Exception{c.socket.sendMessage(new TextMessage(Json.write(Json.map("event_id",UUID.randomUUID().toString(),"type",type,"order_id",c.order,"occurred_at",Instant.now().toString(),"order_version",Math.max(0,c.version),"data",data))));}
 private void close(Connection c,CloseStatus status){connections.remove(c.socket.getId());try{c.socket.close(status);}catch(Exception ignored){}}
 @jakarta.annotation.PreDestroy void shutdown(){executor.close();}
}

@RestController
class TicketController {
 private final TrackingGateway gateway;
 TicketController(TrackingGateway gateway){this.gateway=gateway;}
 @Operation(summary="Get a ticket for live tracking",description="Open /ws/tracking?ticket=<ticket> as a WebSocket within 60 seconds and send {\"type\":\"subscribe\",\"order_id\":\"<id>\"}. The server sends snapshot, status, rider_location and eta events, and a heartbeat every 15 seconds; answer it with {\"type\":\"pong\"}.")
 @ApiResponse(responseCode="200",description="The ticket",content=@Content(schema=@Schema(implementation=ApiSchemas.Ticket.class)))
 @PostMapping("/api/tracking/tickets") ResponseEntity<?> ticket(@RequestBody @Schema(implementation=ApiSchemas.TicketRequest.class) Map<String,Object> body,HttpServletRequest req){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(gateway.ticket(Json.id(body,"order_id"),Actor.from(req)));}
}
