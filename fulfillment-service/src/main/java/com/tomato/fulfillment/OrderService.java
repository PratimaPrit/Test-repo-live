package com.tomato.fulfillment;

import com.tomato.common.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.time.*;
import java.security.MessageDigest;
import java.math.BigDecimal;
import java.util.function.Function;

@Service
public class OrderService {
 public final Db db; final TransactionTemplate tx;
 public OrderService(JdbcTemplate jdbc,PlatformTransactionManager manager){db=new Db(jdbc);tx=new TransactionTemplate(manager);}
 public record Created(Map<String,Object> order,boolean replay){}
 public Created create(Actor actor,String key,Map<String,Object> body){
  actor.require("customer");ApiException.require(key!=null&&!key.isBlank()&&key.length()<=128,400,"IDEMPOTENCY_KEY_REQUIRED","Idempotency-Key must contain 1 to 128 characters.");
  String hash=fingerprint(body);
  return tx.execute(s->{
   db.jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,actor.id()+":"+key);
   var previous=db.rows("SELECT * FROM idempotency WHERE customer_id=?::uuid AND key=?",actor.id(),key);
   if(!previous.isEmpty()){var p=previous.getFirst();ApiException.require(hash.equals(p.get("fingerprint")),409,"IDEMPOTENCY_CONFLICT","Key was used with different content.");return new Created(Json.object(p.get("response")),true);}
   String restaurant=Json.id(body,"restaurant_id");var r=db.one("SELECT * FROM restaurants WHERE id=?::uuid",restaurant);
   ApiException.require(actor.evaluation()==Boolean.TRUE.equals(r.get("evaluation")),403,"SCOPE_MISMATCH","Restaurant belongs to another environment.");
   var location=Json.object(body,"delivery_location");double lat=Json.number(location,"lat",-90,90),lng=Json.number(location,"lng",-180,180);
   String address=actor.evaluation()?Json.str(body.get("delivery_address")):Json.text(body,"delivery_address");
   String notes=Json.str(body.get("notes"));ApiException.require(notes==null||notes.length()<=500,400,"INVALID_INPUT","Notes exceed 500 characters.");
   var items=new ArrayList<Map<String,Object>>();long total=0;
   if(body.get("items") instanceof List<?> list){ApiException.require(!list.isEmpty()&&list.size()<=50,400,"INVALID_CART","Cart must have 1 to 50 items.");
    for(Object raw:list){if(!(raw instanceof Map<?,?>))throw ApiException.invalid("items","INVALID_CART","Every entry in items must be an object.");var item=Json.object(raw);String itemId=Json.id(item,"menu_item_id");int qty=Json.integer(item,"quantity",1,1,20);var menu=db.one("SELECT * FROM menu_items WHERE id=?::uuid AND restaurant_id=?::uuid AND available",itemId,restaurant);long price=((Number)menu.get("price_paise")).longValue();total=Math.addExact(total,price*qty);items.add(Json.map("menu_item_id",itemId,"name",menu.get("name"),"quantity",qty,"unit_price",Money.rupees(price)));}
    if(body.containsKey("total"))ApiException.require(actor.evaluation()&&Money.paise(body,"total")==total,400,"TOTAL_MISMATCH","Total must match catalog prices.");
   }else{ApiException.require(actor.evaluation(),400,"INVALID_CART","Live orders require catalog items.");total=Money.paise(body,"total");}
   ApiException.require(total>0&&total<=10_000_000,400,"INVALID_AMOUNT","Cart total is outside the allowed range.");
   String id=UUID.randomUUID().toString();db.update("INSERT INTO orders(id,customer_id,restaurant_id,total_paise,delivery_lat,delivery_lng,delivery_address,notes,pickup_lat,pickup_lng,cart,evaluation) VALUES (?::uuid,?::uuid,?::uuid,?,?,?,?,?,?,?,?::jsonb,?)",id,actor.id(),restaurant,total,lat,lng,address,notes,r.get("lat"),r.get("lng"),Json.write(Json.map("items",items)),actor.evaluation());
   event(id,actor.id(),"CREATED");var response=view(raw(id));
   db.update("INSERT INTO idempotency(customer_id,key,fingerprint,order_id,response) VALUES (?::uuid,?,?,?::uuid,?::jsonb)",actor.id(),key,hash,id,Json.write(response));return new Created(response,false);
  });
 }
 public Map<String,Object> raw(String id){Json.id(id);return db.one("SELECT * FROM orders WHERE id=?::uuid",id);}
 public Map<String,Object> view(Map<String,Object> o){
  return Json.map("id",o.get("id"),"status",o.get("status"),"total",Money.rupees(o.get("total_paise")),"currency","INR","payment_status",o.get("payment_status"),"refund_status",o.get("refund_status"),"customer_id",o.get("customer_id"),"restaurant_id",o.get("restaurant_id"),"rider_id",o.get("rider_id"),"delivery_location",Json.map("lat",o.get("delivery_lat"),"lng",o.get("delivery_lng")),"delivery_address",o.get("delivery_address"),"items",Json.object(o.get("cart")).get("items"),"eta_seconds",null,"promised_delivery_at",o.get("promised_delivery_at"),"version",o.get("version"),"evaluation",o.get("evaluation"),"created_at",o.get("created_at"),"updated_at",o.get("updated_at"));
 }
 public <T>T locked(String id,Function<Map<String,Object>,T> work){
  var initial=raw(id);return tx.execute(s->{db.jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,1))",Object.class,initial.get("restaurant_id").toString());return work.apply(db.one("SELECT * FROM orders WHERE id=?::uuid FOR UPDATE",id));});
 }
 public Map<String,Object> status(String id,String next,String reason,Actor actor){
  return locked(id,o->{actor.order(o);String current=Json.str(o.get("status"));
   if(current.equals(next)){authorizeTransition(actor,next,o);return view(o);}
   authorizeTransition(actor,next,o);
   switch(next){
    case "ACCEPTED" -> {requireState(current,"PLACED");ApiException.require("SUCCEEDED".equals(o.get("payment_status")),409,"PAYMENT_NOT_CONFIRMED","Verified payment is required.");db.update("UPDATE orders SET status='ACCEPTED',accepted_at=clock_timestamp() WHERE id=?::uuid",id);}
    case "READY" -> {requireState(current,"ACCEPTED");db.update("UPDATE orders SET status='READY',ready_at=clock_timestamp(),next_dispatch_at=clock_timestamp()+interval '5 seconds' WHERE id=?::uuid",id);db.outbox("order.dispatch",id,Json.map("order_id",id));}
    case "PICKED_UP" -> {requireState(current,"READY");ApiException.require(o.get("rider_id")!=null,409,"NOT_ASSIGNED","An accepted assignment is required.");riderLock(Json.str(o.get("rider_id")));db.update("UPDATE riders SET route_started=true WHERE id=?::uuid",o.get("rider_id"));
     var pending=db.rows("SELECT f.id,f.order_id FROM offers f WHERE f.rider_id=?::uuid AND f.status='PENDING'",o.get("rider_id"));for(var f:pending)finishOffer(Json.str(f.get("id")),"REVOKED");
     db.update("UPDATE orders SET status='PICKED_UP',picked_up_at=clock_timestamp() WHERE id=?::uuid",id);
    }
    case "DELIVERED" -> {requireState(current,"PICKED_UP");String rider=Json.str(o.get("rider_id"));riderLock(rider);db.update("UPDATE assignments SET status='DELIVERED',finished_at=clock_timestamp() WHERE order_id=?::uuid AND status='ACTIVE'",id);db.update("UPDATE riders SET assigned=assigned-1 WHERE id=?::uuid",rider);clearRoute(rider);db.update("UPDATE orders SET status='DELIVERED',delivered_at=clock_timestamp() WHERE id=?::uuid",id);}
    case "CANCELLED" -> {ApiException.require(Set.of("PLACED","ACCEPTED").contains(current),409,"CANCELLATION_CUTOFF_REACHED","Food is packed. Contact customer care.");db.update("UPDATE orders SET status='CANCELLED',cancelled_at=clock_timestamp(),refund_status=CASE WHEN payment_status='SUCCEEDED' THEN 'PENDING' ELSE 'NOT_REQUIRED' END WHERE id=?::uuid",id);db.outbox("order.cancelled",id,Json.map("order_id",id,"evaluation",o.get("evaluation"),"amount",Money.rupees(o.get("total_paise"))));}
    default -> throw ApiException.conflict("ILLEGAL_TRANSITION","Unsupported order transition.");
   }event(id,actor.id(),reason);return view(raw(id));
  });
 }
 private void authorizeTransition(Actor a,String next,Map<String,Object> o){
  switch(next){case "ACCEPTED","READY" -> a.require("restaurant");case "PICKED_UP","DELIVERED" -> {a.require("rider");ApiException.require(a.id().equals(o.get("rider_id")),403,"FORBIDDEN","Only the assigned rider may update this order.");}case "CANCELLED" -> {a.require("customer","restaurant","admin");if(a.is("restaurant"))ApiException.require("PLACED".equals(o.get("status"))||"CANCELLED".equals(o.get("status")),409,"ILLEGAL_TRANSITION","Restaurant rejection is allowed before acceptance only.");}default->throw ApiException.conflict("ILLEGAL_TRANSITION","Unsupported order transition.");}
 }
 static void requireState(String current,String expected){ApiException.require(current.equals(expected),409,"ILLEGAL_TRANSITION","Transition is not legal from "+current+".");}
 void event(String id,String actor,String reason){db.update("UPDATE orders SET version=version+1,updated_at=clock_timestamp() WHERE id=?::uuid",id);var o=raw(id);db.update("INSERT INTO order_events(order_id,version,status,actor_id,reason) VALUES (?::uuid,?,?,?,?)",id,o.get("version"),o.get("status"),actor,reason);db.outbox("order.changed",id,Json.map("order_id",id,"version",o.get("version")));}
 Map<String,Object> riderLock(String id){return db.one("SELECT * FROM riders WHERE id=?::uuid FOR UPDATE",id);}
 void clearRoute(String rider){db.update("UPDATE riders SET route_restaurant_id=NULL,route_started=false WHERE id=?::uuid AND reserved+assigned=0",rider);}
 void finishOffer(String offer,String status){var f=db.one("SELECT * FROM offers WHERE id=?::uuid FOR UPDATE",offer);if(!"PENDING".equals(f.get("status")))return;String rider=Json.str(f.get("rider_id")),order=Json.str(f.get("order_id"));riderLock(rider);db.update("UPDATE offers SET status=?,finished_at=clock_timestamp() WHERE id=?::uuid",status,offer);db.update("UPDATE riders SET reserved=reserved-1 WHERE id=?::uuid",rider);clearRoute(rider);db.update("UPDATE orders SET next_dispatch_at=clock_timestamp() WHERE id=?::uuid AND status='READY' AND rider_id IS NULL",order);db.outbox("order.dispatch",order,Json.map("order_id",order));}
 public void paymentEvent(Map<String,Object> message){String id=Json.text(message,"id"),type=Json.text(message,"type");var data=Json.object(message.get("data"));String orderId=Json.text(data,"order_id");locked(orderId,o->{if(db.update("INSERT INTO inbox(id) VALUES (?::uuid) ON CONFLICT DO NOTHING",id)==0)return null;
  ApiException.require(Boolean.TRUE.equals(data.get("evaluation"))==Boolean.TRUE.equals(o.get("evaluation")),409,"SCOPE_MISMATCH","Payment environment mismatch.");
  if(type.equals("payment.succeeded")){ApiException.require(Money.paise(data.get("amount"))==((Number)o.get("total_paise")).longValue(),409,"AMOUNT_MISMATCH","Payment amount differs from order.");db.update("UPDATE orders SET payment_status='SUCCEEDED',paid_at=COALESCE(paid_at,clock_timestamp()),refund_status=CASE WHEN status='CANCELLED' AND refund_status='NOT_REQUIRED' THEN 'PENDING' ELSE refund_status END WHERE id=?::uuid",orderId);
   if("CANCELLED".equals(o.get("status")))db.outbox("order.cancelled",orderId,Json.map("order_id",orderId,"evaluation",o.get("evaluation"),"amount",Money.rupees(o.get("total_paise"))));
  }else if(type.equals("refund.updated")){String state=Json.text(data,"status");if(Set.of("PENDING","SUCCEEDED","FAILED").contains(state))db.update("UPDATE orders SET refund_status=? WHERE id=?::uuid AND refund_status<>'SUCCEEDED'",state,orderId);}
  event(orderId,"payment",type);return null;
 });}
 public Map<String,Object> reassign(String id,Actor actor,String reason){actor.require("admin");return locked(id,o->{actor.order(o);requireState(Json.str(o.get("status")),"READY");String rider=Json.str(o.get("rider_id"));if(rider!=null){riderLock(rider);db.update("UPDATE assignments SET status='REVOKED',finished_at=clock_timestamp() WHERE order_id=?::uuid AND status='ACTIVE'",id);db.update("UPDATE riders SET assigned=assigned-1 WHERE id=?::uuid",rider);clearRoute(rider);}for(var f:db.rows("SELECT id FROM offers WHERE order_id=?::uuid AND status='PENDING'",id))finishOffer(Json.str(f.get("id")),"REVOKED");db.update("UPDATE orders SET rider_id=NULL,next_dispatch_at=clock_timestamp() WHERE id=?::uuid",id);event(id,actor.id(),reason);db.outbox("order.dispatch",id,Json.map("order_id",id));return view(raw(id));});}
 private static Object canonical(Object v){if(v instanceof Map<?,?> m){var t=new TreeMap<String,Object>();m.forEach((k,x)->t.put(k.toString(),canonical(x)));return t;}if(v instanceof List<?> l)return l.stream().map(OrderService::canonical).toList();if(v instanceof Number n)return new BigDecimal(n.toString()).stripTrailingZeros();return v;}
 private static String fingerprint(Object b){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Json.write(canonical(b)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
