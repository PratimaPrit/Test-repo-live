package com.tomato.fulfillment;

import com.tomato.common.*;
import org.junit.jupiter.api.*;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;
import static org.junit.jupiter.api.Assertions.*;

/** Runs the production services against an isolated PostgreSQL schema. */
class DispatchRaceIT {
 static PostgreSQLContainer postgres;
 static DriverManagerDataSource source;
 static String schema;
 OrderService orders;DispatchService dispatch;LocationClient location;
 String restaurant,customer,rider;
 static class LocationClient extends InternalClient {
  boolean online=true;
  LocationClient(){super(null,"test");}
  @Override public Map<String,Object> get(String service,String path){return Json.map("online",online,"observed_at",Instant.now().toString(),"lat",0d,"lng",0d);}
 }
 @BeforeAll static void database(){
  String url=System.getenv("TEST_DATABASE_URL"),user=System.getenv().getOrDefault("TEST_DATABASE_USER","postgres"),password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","");
  if(url==null){
   boolean available=DockerClientFactory.instance().isDockerAvailable();
   if(Boolean.getBoolean("requireDockerTests"))assertTrue(available,"Docker is required for integration tests in CI.");
   Assumptions.assumeTrue(available,"Provide Docker or TEST_DATABASE_URL for PostgreSQL integration tests.");
   postgres=new PostgreSQLContainer("postgres:17.7-alpine");postgres.start();url=postgres.getJdbcUrl();user=postgres.getUsername();password=postgres.getPassword();
  }
  schema="dispatch_test_"+UUID.randomUUID().toString().replace("-","");
  Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
  source=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema,user,password);
 }
 @AfterAll static void close(){
  if(source!=null)new JdbcTemplate(source).execute("DROP SCHEMA "+schema+" CASCADE");
  if(postgres!=null)postgres.stop();
 }
 @BeforeEach void fixture(){
  var jdbc=new JdbcTemplate(source);orders=new OrderService(jdbc,new DataSourceTransactionManager(source));location=new LocationClient();dispatch=new DispatchService(orders,location);
  restaurant=UUID.randomUUID().toString();customer=UUID.randomUUID().toString();rider=newRider();
  orders.db.update("INSERT INTO restaurants(id,lat,lng,evaluation) VALUES (?::uuid,0,0,true)",restaurant);
 }
 String newRider(){return newRider(2);}
 String newRider(int capacity){String id=UUID.randomUUID().toString();orders.db.update("INSERT INTO riders(id,capacity,evaluation) VALUES (?::uuid,?,true)",id,capacity);return id;}
 Actor customer(){return new Actor(customer,"customer",true,null);}
 Actor restaurant(){return new Actor(restaurant,"restaurant",true,null);}
 Actor rider(String id){return new Actor(id,"rider",true,null);}
 Map<String,Object> body(){return Json.map("restaurant_id",restaurant,"total",125,"delivery_location",Json.map("lat",0d,"lng",.001d));}
 String placed(){return Json.str(orders.create(customer(),UUID.randomUUID().toString(),body()).order().get("id"));}
 void paid(String id){orders.paymentEvent(Json.map("id",UUID.randomUUID().toString(),"type","payment.succeeded","data",Json.map("order_id",id,"amount",125,"evaluation",true)));}
 String ready(){String id=placed();paid(id);orders.status(id,"ACCEPTED","test",restaurant());orders.status(id,"READY","test",restaurant());return id;}
 Map<String,Object> candidate(String id,double distance){return Json.map("rider_id",id,"distance_km",distance,"lat",0d,"lng",0d,"online",true,"observed_at",Instant.now().toString());}
 String offer(String id){return Json.str(orders.db.one("SELECT id FROM offers WHERE order_id=?::uuid AND status='PENDING'",id).get("id"));}
 long count(String sql,Object...args){return orders.db.jdbc.queryForObject(sql,Long.class,args);}
 static void parallel(int count,IntConsumer work)throws Exception{
  var pool=Executors.newFixedThreadPool(count);var gate=new CountDownLatch(1);var tasks=new ArrayList<Future<?>>();
  try{for(int i=0;i<count;i++){int n=i;tasks.add(pool.submit(()->{try{gate.await();work.accept(n);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}}));}gate.countDown();for(var task:tasks)task.get(60,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
 }
 @Test void concurrentProductionDispatchAndAcceptanceHaveOneAssignment()throws Exception{
  String id=ready(),other=newRider();var candidates=List.of(candidate(rider,0),candidate(other,1));
  parallel(24,i->dispatch.offer(id,candidates));
  assertEquals(1,count("SELECT count(*) FROM offers WHERE order_id=?::uuid AND status='PENDING'",id));
  String pending=offer(id),chosen=Json.str(orders.db.one("SELECT rider_id FROM offers WHERE id=?::uuid",pending).get("rider_id"));
  parallel(24,i->dispatch.accept(chosen,pending,rider(chosen)));
  assertEquals(1,count("SELECT count(*) FROM assignments WHERE order_id=?::uuid AND status='ACTIVE'",id));
  assertEquals(1,count("SELECT assigned FROM riders WHERE id=?::uuid",chosen));
 }
 @Test void concurrentOrdersNeverExceedRiderCapacity()throws Exception{
  var ids=new ArrayList<String>();for(int i=0;i<16;i++)ids.add(ready());
  parallel(ids.size(),i->dispatch.offer(ids.get(i),List.of(candidate(rider,0))));
  var pending=orders.db.rows("SELECT id FROM offers WHERE rider_id=?::uuid AND status='PENDING'",rider);assertEquals(2,pending.size());
  parallel(2,i->dispatch.accept(rider,Json.str(pending.get(i).get("id")),rider(rider)));
  assertEquals(2,count("SELECT assigned+reserved FROM riders WHERE id=?::uuid",rider));
  assertEquals(2,count("SELECT count(*) FROM assignments WHERE rider_id=?::uuid AND status='ACTIVE'",rider));
 }
 @Test void riderCapacityAboveTwoIsUsedAndNeverExceeded()throws Exception{
  String big=newRider(3);var ids=new ArrayList<String>();for(int i=0;i<8;i++)ids.add(ready());
  parallel(ids.size(),i->dispatch.offer(ids.get(i),List.of(candidate(big,0))));
  var pending=orders.db.rows("SELECT id FROM offers WHERE rider_id=?::uuid AND status='PENDING'",big);assertEquals(3,pending.size());
  parallel(3,i->dispatch.accept(big,Json.str(pending.get(i).get("id")),rider(big)));
  assertEquals(3,count("SELECT assigned FROM riders WHERE id=?::uuid",big));
  assertEquals(List.of(0,1,2),orders.db.rows("SELECT route_position FROM orders WHERE rider_id=?::uuid ORDER BY route_position",big).stream().map(x->x.get("route_position")).toList());
  for(var o:orders.db.rows("SELECT id FROM orders WHERE rider_id=?::uuid",big))orders.status(Json.str(o.get("id")),"PICKED_UP","test",rider(big));
  for(var o:orders.db.rows("SELECT id FROM orders WHERE rider_id=?::uuid",big))orders.status(Json.str(o.get("id")),"DELIVERED","test",rider(big));
  assertEquals(0,count("SELECT reserved+assigned FROM riders WHERE id=?::uuid",big));
 }
 @Test void expiredOfferIsRejectedAndNextRiderGetsOffer(){
  String id=ready(),next=newRider();var candidates=List.of(candidate(rider,0),candidate(next,1));dispatch.offer(id,candidates);String old=offer(id);
  orders.db.update("UPDATE offers SET expires_at=clock_timestamp()-interval '1 second' WHERE id=?::uuid",old);
  assertEquals("OFFER_EXPIRED",assertThrows(ApiException.class,()->dispatch.accept(rider,old,rider(rider))).code);
  dispatch.expire(old);dispatch.offer(id,candidates);
  assertEquals(next,orders.db.one("SELECT rider_id FROM offers WHERE order_id=?::uuid AND status='PENDING'",id).get("rider_id"));
  assertEquals(0,count("SELECT reserved FROM riders WHERE id=?::uuid",rider));
 }
 @Test void creationIsIdempotentUnderConcurrency()throws Exception{
  String key=UUID.randomUUID().toString();var ids=ConcurrentHashMap.<String>newKeySet();
  parallel(16,i->ids.add(Json.str(orders.create(customer(),key,body()).order().get("id"))));assertEquals(1,ids.size());
  var changed=body();changed.put("total",126);
  assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(ApiException.class,()->orders.create(customer(),key,changed)).code);
 }
 @Test void paymentGateCancellationCutoffAndDeliveryReleaseCapacity(){
  String id=placed();assertEquals("PAYMENT_NOT_CONFIRMED",assertThrows(ApiException.class,()->orders.status(id,"ACCEPTED","test",restaurant())).code);
  assertThrows(ApiException.class,()->orders.status(id,"READY","test",restaurant()));paid(id);orders.status(id,"ACCEPTED","test",restaurant());orders.status(id,"READY","test",restaurant());
  assertThrows(ApiException.class,()->orders.status(id,"CANCELLED","test",customer()));
  dispatch.offer(id,List.of(candidate(rider,0)));dispatch.accept(rider,offer(id),rider(rider));
  assertThrows(ApiException.class,()->orders.status(id,"DELIVERED","test",rider(rider)));
  orders.status(id,"PICKED_UP","test",rider(rider));orders.status(id,"DELIVERED","test",rider(rider));
  assertEquals(0,count("SELECT reserved+assigned FROM riders WHERE id=?::uuid",rider));
  assertEquals(false,orders.db.one("SELECT route_started FROM riders WHERE id=?::uuid",rider).get("route_started"));
 }
 @Test void cancellationBeforeReadyAndDuplicatePaymentRemainConsistent(){
  String id=placed();orders.status(id,"CANCELLED","test",customer());paid(id);paid(id);
  assertEquals("CANCELLED",orders.raw(id).get("status"));assertEquals("PENDING",orders.raw(id).get("refund_status"));
  assertThrows(ApiException.class,()->orders.status(id,"ACCEPTED","test",restaurant()));
 }
 @Test void offlineRiderCannotAccept(){String id=ready();dispatch.offer(id,List.of(candidate(rider,0)));String pending=offer(id);location.online=false;assertEquals("RIDER_OFFLINE",assertThrows(ApiException.class,()->dispatch.accept(rider,pending,rider(rider))).code);}
 @Test void occupiedRidersAreNotReportedAsAvailable(){
  String a=ready(),b=ready();dispatch.offer(a,List.of(candidate(rider,0)));dispatch.accept(rider,offer(a),rider(rider));dispatch.offer(b,List.of(candidate(rider,0)));dispatch.accept(rider,offer(b),rider(rider));
  String third=ready();assertFalse(dispatch.offer(third,List.of(candidate(rider,0))));assertEquals(0,((Number)orders.raw(third).get("latest_search_count")).intValue());
 }
 @Test void surgePrefersFreeRiderOverNearbyLoadedRider(){
  String first=ready();dispatch.offer(first,List.of(candidate(rider,0)));dispatch.accept(rider,offer(first),rider(rider));
  String free=newRider(),second=ready();ready();
  dispatch.offer(second,List.of(candidate(rider,0),candidate(free,.5)));
  assertEquals(free,orders.db.one("SELECT rider_id FROM offers WHERE order_id=?::uuid AND status='PENDING'",second).get("rider_id"));
 }
}
