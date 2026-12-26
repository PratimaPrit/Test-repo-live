package com.tomato.fulfillment;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.*;
import java.time.*;

@RestController
public class FulfillmentController {
 private final OrderService orders;private final DispatchService dispatch;private final InternalClient client;
 public FulfillmentController(OrderService orders,DispatchService dispatch,InternalClient client){this.orders=orders;this.dispatch=dispatch;this.client=client;}
 @PostMapping("/api/orders") ResponseEntity<?> create(@RequestHeader("Idempotency-Key")String key,@RequestBody Map<String,Object> body,HttpServletRequest req){var result=orders.create(Actor.from(req),key,body);return ResponseEntity.status(result.replay()?200:201).body(result.order());}
 @GetMapping("/api/orders/{id}") Map<String,Object> get(@PathVariable String id,HttpServletRequest req){var o=orders.raw(id);Actor.from(req).order(o);var result=orders.view(o);var tracking=tracking(id);result.put("eta_seconds",tracking.get("eta_seconds"));result.put("rider",tracking.get("rider"));return result;}
 @PostMapping("/api/orders/{id}/status") Map<String,Object> status(@PathVariable String id,@RequestBody Map<String,Object> body,HttpServletRequest req){return orders.status(id,Json.text(body,"status"),Json.str(body.get("reason")),Actor.from(req));}
 @GetMapping("/api/riders/{id}/offers") Map<String,Object> offers(@PathVariable String id,HttpServletRequest req){var a=Actor.from(req);a.require("rider");a.self(id);Json.id(id);return Json.map("offers",orders.db.rows("SELECT f.id AS offer_id,f.order_id FROM offers f JOIN orders o ON o.id=f.order_id WHERE f.rider_id=?::uuid AND f.status='PENDING' AND f.expires_at>clock_timestamp() AND o.evaluation=? ORDER BY f.created_at",id,a.evaluation()));}
 @GetMapping("/api/riders/{id}/workload") Map<String,Object> workload(@PathVariable String id,HttpServletRequest req){
  var a=Actor.from(req);a.require("rider");a.self(id);Json.id(id);
  return orders.db.one("SELECT r.capacity,r.reserved,r.assigned,(SELECT count(*) FROM offers f WHERE f.rider_id=r.id AND f.status='PENDING') AS pending_offers,(SELECT count(*) FROM assignments x WHERE x.rider_id=r.id AND x.status='ACTIVE') AS active_assignments FROM riders r WHERE r.id=?::uuid AND r.evaluation=?",id,a.evaluation());
 }
 @GetMapping("/api/orders/{id}/assignment-audit") Map<String,Object> assignmentAudit(@PathVariable String id,HttpServletRequest req){
  var a=Actor.from(req);a.require("customer","admin");a.order(orders.raw(id));
  return orders.db.one("SELECT count(*) FILTER (WHERE status='ACTIVE') AS active_assignments,count(*) AS total_assignments FROM assignments WHERE order_id=?::uuid",id);
 }
 @PostMapping("/api/riders/{id}/offers/{offerId}/accept") Map<String,Object> accept(@PathVariable String id,@PathVariable String offerId,HttpServletRequest req){return dispatch.accept(id,offerId,Actor.from(req));}
 @PostMapping("/api/riders/{id}/offers/{offerId}/reject") Map<String,Object> reject(@PathVariable String id,@PathVariable String offerId,HttpServletRequest req){return dispatch.reject(id,offerId,Actor.from(req));}
 @PostMapping("/api/admin/orders/{id}/reassign") Map<String,Object> reassign(@PathVariable String id,@RequestBody Map<String,Object> body,HttpServletRequest req){return orders.reassign(id,Actor.from(req),Json.text(body,"reason"));}
 @GetMapping("/api/restaurants/{id}/menu") Map<String,Object> menu(@PathVariable String id,HttpServletRequest req){var a=Actor.from(req);Json.id(id);var restaurant=orders.db.one("SELECT * FROM restaurants WHERE id=?::uuid",id);ApiException.require(a.evaluation()==Boolean.TRUE.equals(restaurant.get("evaluation")),404,"NOT_FOUND","Restaurant not found.");return Json.map("items",orders.db.rows("SELECT id,name,price_paise,available FROM menu_items WHERE restaurant_id=?::uuid ORDER BY id",id).stream().map(m->Json.map("id",m.get("id"),"name",m.get("name"),"price",Money.rupees(m.get("price_paise")),"currency","INR","available",m.get("available"))).toList());}
 @PostMapping("/api/restaurants/{id}/menu") ResponseEntity<?> item(@PathVariable String id,@RequestBody Map<String,Object> body,HttpServletRequest req){var a=Actor.from(req);a.require("restaurant","admin");a.self(id);Json.id(id);String name=Json.text(body,"name");ApiException.require(name.length()<=200,400,"INVALID_INPUT","Menu name is too long.");String item=UUID.randomUUID().toString();orders.db.update("INSERT INTO menu_items(id,restaurant_id,name,price_paise) VALUES (?::uuid,?::uuid,?,?)",item,id,name,Money.paise(body.get("price")));return ResponseEntity.status(201).body(Json.map("id",item));}
 @PatchMapping("/api/restaurants/{id}/menu/{itemId}") Map<String,Object> updateItem(@PathVariable String id,@PathVariable String itemId,@RequestBody Map<String,Object> body,HttpServletRequest req){var a=Actor.from(req);a.require("restaurant","admin");a.self(id);Json.id(id);Json.id(itemId);var item=orders.db.one("SELECT * FROM menu_items WHERE id=?::uuid AND restaurant_id=?::uuid",itemId,id);orders.db.update("UPDATE menu_items SET name=?,price_paise=?,available=? WHERE id=?::uuid",menuName(body,Json.str(item.get("name"))),body.containsKey("price")?Money.paise(body.get("price")):item.get("price_paise"),Json.bool(body,"available",Boolean.TRUE.equals(item.get("available"))),itemId);return Json.map("id",itemId);}
 @PostMapping("/internal/actors") Map<String,Object> actor(@RequestBody Map<String,Object> body){String id=Json.text(body,"id");Json.id(id);boolean eval=Boolean.TRUE.equals(body.get("evaluation"));if("rider".equals(body.get("role"))){orders.db.update("INSERT INTO riders(id,capacity,evaluation) VALUES (?::uuid,?,?) ON CONFLICT DO NOTHING",id,Json.integer(body,"capacity",2,1,10),eval);}else if("restaurant".equals(body.get("role"))){orders.db.update("INSERT INTO restaurants(id,lat,lng,evaluation) VALUES (?::uuid,?,?,?) ON CONFLICT DO NOTHING",id,Json.number(body,"lat",-85,85),Json.number(body,"lng",-180,180),eval);if(eval)orders.db.update("INSERT INTO menu_items(id,restaurant_id,name,price_paise) SELECT ?::uuid,?::uuid,'Evaluation meal',12500 WHERE NOT EXISTS(SELECT 1 FROM menu_items WHERE restaurant_id=?::uuid)",UUID.randomUUID().toString(),id,id);}return Json.map("id",id);}
 @GetMapping("/internal/orders/{id}") Map<String,Object> internal(@PathVariable String id){return orders.view(orders.raw(id));}
 @GetMapping("/internal/orders/{id}/tracking") public Map<String,Object> tracking(@PathVariable String id){
  var o=orders.raw(id);var data=orders.view(o);Map<String,Object> rider=null;Long eta=null;
  if("DELIVERED".equals(o.get("status")))eta=0L;
  else if(o.get("rider_id")!=null&&!"CANCELLED".equals(o.get("status"))){
   try{rider=client.get("location","/internal/riders/"+o.get("rider_id")+"/location?evaluation="+o.get("evaluation"));
    if(DispatchService.fresh(rider)){
     double lat=((Number)rider.get("lat")).doubleValue(),lng=((Number)rider.get("lng")).doubleValue();long time=0;
     var route=orders.db.rows("SELECT * FROM orders WHERE rider_id=?::uuid AND status IN ('READY','PICKED_UP') ORDER BY route_position,created_at",o.get("rider_id"));
     if(route.stream().anyMatch(x->"READY".equals(x.get("status")))){time+=Geo.seconds(lat,lng,DispatchService.num(o,"pickup_lat"),DispatchService.num(o,"pickup_lng"))+120;lat=DispatchService.num(o,"pickup_lat");lng=DispatchService.num(o,"pickup_lng");}
     for(var stop:route){time+=Geo.seconds(lat,lng,DispatchService.num(stop,"delivery_lat"),DispatchService.num(stop,"delivery_lng"))+120;lat=DispatchService.num(stop,"delivery_lat");lng=DispatchService.num(stop,"delivery_lng");if(stop.get("id").equals(id)){eta=time;break;}}
    }
   }catch(ApiException e){rider=Json.map("rider_id",o.get("rider_id"),"stale",true,"online",false);}
  }
  data.put("rider",rider);data.put("eta_seconds",eta);data.put("eta_method","DISTANCE_ESTIMATE");data.put("as_of",Instant.now().toString());return data;
 }
 @GetMapping("/internal/orders/{id}/delays") Map<String,Object> delays(@PathVariable String id){var o=orders.raw(id);var reasons=new ArrayList<String>();Instant now=Instant.now();String status=Json.str(o.get("status"));boolean terminal=Set.of("DELIVERED","CANCELLED").contains(status);boolean late=!terminal&&now.isAfter((Instant)o.get("promised_delivery_at"));
  if(!terminal){if("PENDING".equals(o.get("payment_status"))&&age(o,"created_at",now)>300)reasons.add("PAYMENT_PENDING");if(status.equals("PLACED")&&o.get("paid_at")!=null&&age(o,"paid_at",now)>120)reasons.add("RESTAURANT_ACCEPTANCE_PENDING");if(status.equals("ACCEPTED")&&age(o,"accepted_at",now)>1200)reasons.add("PREPARATION_DELAY");if(status.equals("READY")&&o.get("rider_id")==null&&age(o,"ready_at",now)>120){if(o.get("latest_search_count") instanceof Number n&&n.intValue()==0)reasons.add("NO_AVAILABLE_RIDER");if(!orders.db.rows("SELECT id FROM offers WHERE order_id=?::uuid AND status='EXPIRED' LIMIT 1",id).isEmpty())reasons.add("OFFER_TIMEOUT");}if(o.get("rider_id")!=null){var tr=tracking(id);if(tr.get("rider") instanceof Map<?,?> r&&Boolean.TRUE.equals(r.get("stale")))reasons.add("RIDER_LOCATION_STALE");}if(late)reasons.add("DELIVERY_DELAY");}
  if(reasons.isEmpty())reasons.add(late?"UNKNOWN":"NOT_DELAYED");return Json.map("order_id",id,"status",status,"is_late",late,"target_passed",now.isAfter((Instant)o.get("promised_delivery_at")),"delay_reasons",reasons,"as_of",now.toString(),"order_version",o.get("version"));
 }
 @GetMapping("/api/admin/delays") Map<String,Object> allDelays(HttpServletRequest req){var a=Actor.from(req);a.require("admin");return Json.map("orders",orders.db.rows("SELECT id,status,ready_at,promised_delivery_at FROM orders WHERE evaluation=? AND status NOT IN ('DELIVERED','CANCELLED') AND (promised_delivery_at<clock_timestamp() OR ready_at<clock_timestamp()-interval '2 minutes') ORDER BY created_at LIMIT 200",a.evaluation()).stream().map(row->delays(Json.str(row.get("id")))).toList());}
 static String menuName(Map<String,Object> body,String fallback){String name=Json.optionalText(body,"name",fallback,200);ApiException.require(!name.isBlank(),400,"INVALID_INPUT","Menu name is required.");return name;}
 private static long age(Map<String,Object> o,String key,Instant now){return o.get(key) instanceof Instant t?Duration.between(t,now).toSeconds():0;}
}
