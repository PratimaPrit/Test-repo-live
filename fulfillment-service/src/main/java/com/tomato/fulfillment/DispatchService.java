package com.tomato.fulfillment;

import com.tomato.common.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.time.*;

@Service
public class DispatchService {
 private final OrderService orders;private final InternalClient client;
 public DispatchService(OrderService orders,InternalClient client){this.orders=orders;this.client=client;}
 @SuppressWarnings("unchecked") public void dispatch(String id){
  var initial=orders.raw(id);if(!"READY".equals(initial.get("status"))||initial.get("rider_id")!=null)return;
  for(double radius:new double[]{2,5,8}){
   var data=client.get("location","/internal/candidates?lat="+initial.get("pickup_lat")+"&lng="+initial.get("pickup_lng")+"&radius="+radius+"&evaluation="+initial.get("evaluation"));
   var candidates=(List<Map<String,Object>>)data.get("riders");
   boolean done=offer(id,candidates,radius);if(done)return;
  }
 }
 public boolean offer(String id,List<Map<String,Object>> candidates){return offer(id,candidates,8);}
 public boolean offer(String id,List<Map<String,Object>> candidates,double radius){return orders.locked(id,o->{
  var db=orders.db;if(!"READY".equals(o.get("status"))||o.get("rider_id")!=null)return true;
  if(!db.rows("SELECT id FROM offers WHERE order_id=?::uuid AND status='PENDING'",id).isEmpty())return true;
  db.update("UPDATE orders SET latest_search_at=clock_timestamp(),latest_search_count=?,next_dispatch_at=clock_timestamp()+interval '5 seconds' WHERE id=?::uuid",0,id);
  var ranked=surgeRank(db,o,candidates,radius);
  for(var c:ranked){String rider=Json.text(c,"rider_id");if(!fresh(c))continue;
   if(!db.rows("SELECT id FROM offers WHERE order_id=?::uuid AND rider_id=?::uuid AND finished_at>clock_timestamp()-interval '60 seconds' AND status IN ('EXPIRED','REJECTED','REVOKED')",id,rider).isEmpty())continue;
   var eligible=db.rows("SELECT * FROM riders WHERE id=?::uuid AND evaluation=? AND reserved+assigned<capacity AND NOT route_started AND (route_restaurant_id IS NULL OR route_restaurant_id=?::uuid) FOR UPDATE SKIP LOCKED",rider,o.get("evaluation"),o.get("restaurant_id"));if(eligible.isEmpty())continue;
   var route=db.rows("SELECT DISTINCT x.* FROM orders x LEFT JOIN offers f ON f.order_id=x.id AND f.status='PENDING' WHERE (x.rider_id=?::uuid OR f.rider_id=?::uuid) AND x.status IN ('READY','PICKED_UP') ORDER BY x.route_position,x.created_at",rider,rider);
   if(route.stream().anyMatch(x->!"READY".equals(x.get("status"))))continue;
   int position=insertion(route,o);if(position<0)continue;
   route.add(position,o);long[] arrivals=arrivals(route);
   long toPickup=Geo.seconds(num(c,"lat"),num(c,"lng"),num(o,"pickup_lat"),num(o,"pickup_lng"))+120;
   if(breaksCommitment(route,position,toPickup,arrivals))continue;
   for(int i=0;i<arrivals.length;i++)db.update("UPDATE orders SET route_position=? WHERE id=?::uuid",i,route.get(i).get("id"));
   String offer=UUID.randomUUID().toString();db.update("UPDATE riders SET reserved=reserved+1,route_restaurant_id=?::uuid WHERE id=?::uuid",o.get("restaurant_id"),rider);
   db.update("INSERT INTO offers(id,order_id,rider_id,status) VALUES (?::uuid,?::uuid,?::uuid,'PENDING')",offer,id,rider);
   db.update("UPDATE orders SET latest_search_count=1,eta_commitment=clock_timestamp()+(? * interval '1 second') WHERE id=?::uuid",toPickup+arrivals[position],id);
   return true;
  }return false;
 });}
 /** Under local scarcity, add a demand-weighted penalty for already occupied riders.
  * Distance remains the deciding factor when nearby supply meets or exceeds demand.
  */
 private static List<Map<String,Object>> surgeRank(Db db,Map<String,Object> order,List<Map<String,Object>> candidates,double radius){
  if(candidates.size()<2)return candidates;
  double lat=num(order,"pickup_lat"),lng=num(order,"pickup_lng");
  double latPad=radius/110.574,cos=Math.max(0.1,Math.cos(Math.toRadians(lat))),lngPad=radius/(111.320*cos);
  var nearby=db.rows("SELECT pickup_lat,pickup_lng FROM orders WHERE status='READY' AND rider_id IS NULL AND evaluation=? AND pickup_lat BETWEEN ? AND ? AND pickup_lng BETWEEN ? AND ?",order.get("evaluation"),lat-latPad,lat+latPad,lng-lngPad,lng+lngPad);
  long demand=nearby.stream().filter(x->Geo.km(lat,lng,num(x,"pickup_lat"),num(x,"pickup_lng"))<=radius).count();
  var ids=candidates.stream().map(c->Json.text(c,"rider_id")).filter(Objects::nonNull).distinct().toList();
  if(ids.isEmpty())return candidates;
  String placeholders=String.join(",",Collections.nCopies(ids.size(),"?::uuid"));var args=new ArrayList<Object>(ids);args.add(order.get("evaluation"));
  args.add(order.get("restaurant_id"));var riders=db.rows("SELECT id,capacity,reserved,assigned FROM riders WHERE id IN ("+placeholders+") AND evaluation=? AND reserved+assigned<capacity AND NOT route_started AND (route_restaurant_id IS NULL OR route_restaurant_id=?::uuid)",args.toArray());
  double pressure=(double)Math.max(1,demand)/Math.max(1,riders.size());
  if(pressure<1.0)return candidates;
  var loads=new HashMap<String,Integer>();for(var rider:riders)loads.put(Json.str(rider.get("id")),Json.integer(rider,"reserved",0,0,100)+Json.integer(rider,"assigned",0,0,100));
  double weight=2.0*Math.min(4.0,pressure);
  var ranked=new ArrayList<>(candidates);ranked.sort(Comparator.comparingDouble(c->num(c,"distance_km")+weight*loads.getOrDefault(Json.text(c,"rider_id"),0)));
  return ranked;
 }
 public Map<String,Object> accept(String rider,String offer,Actor actor){actor.require("rider");actor.self(rider);Json.id(offer);var f=orders.db.one("SELECT * FROM offers WHERE id=?::uuid AND rider_id=?::uuid",offer,rider);String id=Json.str(f.get("order_id"));
  var location=client.get("location","/internal/riders/"+rider+"/location?evaluation="+actor.evaluation());
  return orders.locked(id,o->{
   ApiException.require(actor.evaluation()==Boolean.TRUE.equals(o.get("evaluation")),404,"NOT_FOUND","Offer not found.");var db=orders.db;var current=db.one("SELECT * FROM offers WHERE id=?::uuid FOR UPDATE",offer);var r=orders.riderLock(rider);
   if("ACCEPTED".equals(current.get("status")))return acceptance(current);
   ApiException.require("PENDING".equals(current.get("status")),409,"OFFER_EXPIRED","Offer is no longer active.");
   ApiException.require(fresh(location),409,"RIDER_OFFLINE","Send a fresh location before accepting.");
   OrderService.requireState(Json.str(o.get("status")),"READY");ApiException.require(o.get("rider_id")==null&&!Boolean.TRUE.equals(r.get("route_started")),409,"ASSIGNMENT_CONFLICT","The order or route is no longer available.");
   var route=db.rows("SELECT * FROM orders WHERE rider_id=?::uuid AND status IN ('READY','PICKED_UP') ORDER BY route_position,created_at",rider);ApiException.require(insertion(route,o)>=0,409,"BATCH_INCOMPATIBLE","The route no longer fits the batch delay budget.");
   int updated=db.update("UPDATE offers SET status='ACCEPTED',finished_at=clock_timestamp() WHERE id=?::uuid AND status='PENDING' AND expires_at>clock_timestamp()",offer);ApiException.require(updated==1,409,"OFFER_EXPIRED","Offer acceptance deadline has passed.");
   db.update("UPDATE riders SET reserved=reserved-1,assigned=assigned+1 WHERE id=?::uuid",rider);db.update("INSERT INTO assignments(id,order_id,rider_id,offer_id) VALUES (?::uuid,?::uuid,?::uuid,?::uuid)",UUID.randomUUID().toString(),id,rider,offer);db.update("UPDATE orders SET rider_id=?::uuid WHERE id=?::uuid",rider,id);orders.event(id,rider,"ASSIGNED");return acceptance(db.one("SELECT * FROM offers WHERE id=?::uuid",offer));
  });
 }
 public Map<String,Object> reject(String rider,String offer,Actor a){a.require("rider");a.self(rider);var f=orders.db.one("SELECT * FROM offers WHERE id=?::uuid AND rider_id=?::uuid",offer,rider);return orders.locked(Json.str(f.get("order_id")),o->{ApiException.require(a.evaluation()==Boolean.TRUE.equals(o.get("evaluation")),404,"NOT_FOUND","Offer not found.");orders.finishOffer(offer,"REJECTED");return Json.map("offer_id",offer,"status",orders.db.one("SELECT status FROM offers WHERE id=?::uuid",offer).get("status"));});}
 public void expire(String offer){var f=orders.db.one("SELECT * FROM offers WHERE id=?::uuid",offer);orders.locked(Json.str(f.get("order_id")),o->{if(!orders.db.rows("SELECT id FROM offers WHERE id=?::uuid AND status='PENDING' AND expires_at<=clock_timestamp()",offer).isEmpty())orders.finishOffer(offer,"EXPIRED");return null;});}
 public static boolean fresh(Map<String,Object> location){try{return Boolean.TRUE.equals(location.get("online"))&&Duration.between(Instant.parse(location.get("observed_at").toString()),Instant.now()).toMillis()<60000;}catch(Exception e){return false;}}
 static double num(Map<String,Object> o,String key){return ((Number)o.get(key)).doubleValue();}
 static long leg(Map<String,Object> a,Map<String,Object> b){return Geo.seconds(num(a,"delivery_lat"),num(a,"delivery_lng"),num(b,"delivery_lat"),num(b,"delivery_lng"));}
 static long direct(Map<String,Object> a){return Geo.seconds(num(a,"pickup_lat"),num(a,"pickup_lng"),num(a,"delivery_lat"),num(a,"delivery_lng"))+120;}
 /** Seconds from pickup until each stop of the route is delivered, handovers included. */
 private static long[] arrivals(List<Map<String,Object>> route){
  var arrivals=new long[route.size()];
  for(int i=0;i<arrivals.length;i++)arrivals[i]=i==0?direct(route.getFirst()):arrivals[i-1]+leg(route.get(i-1),route.get(i))+120;
  return arrivals;
 }
 /** Where the order fits best in the route, or -1 when some customer would wait over five minutes longer than for a direct delivery. */
 public static int insertion(List<Map<String,Object>> route,Map<String,Object> added){
  int best=-1;long bestTotal=Long.MAX_VALUE;
  for(int at=0;at<=route.size();at++){
   var tried=new ArrayList<>(route);tried.add(at,added);
   var arrivals=arrivals(tried);boolean fits=true;long total=0;
   for(int i=0;i<arrivals.length;i++){fits&=arrivals[i]-direct(tried.get(i))<=300;total+=arrivals[i];}
   if(fits&&total<=bestTotal){best=at;bestTotal=total;}
  }
  return best;
 }
 /** Whether the order at {@code added} would make another one over five minutes later than its customer was told. */
 private static boolean breaksCommitment(List<Map<String,Object>> route,int added,long toPickup,long[] arrivals){
  var pickup=Instant.now().plusSeconds(toPickup);
  for(int i=0;i<arrivals.length;i++)
   if(i!=added&&route.get(i).get("eta_commitment") instanceof Instant promised&&pickup.plusSeconds(arrivals[i]).isAfter(promised.plusSeconds(300)))return true;
  return false;
 }
 private static Map<String,Object> acceptance(Map<String,Object> f){return Json.map("offer_id",f.get("id"),"order_id",f.get("order_id"),"rider_id",f.get("rider_id"),"assignment_status","ACCEPTED","assigned_at",f.get("finished_at"));}
}
