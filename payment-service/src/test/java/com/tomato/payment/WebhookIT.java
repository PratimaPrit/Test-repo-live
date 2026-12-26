package com.tomato.payment;
import com.tomato.common.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
class WebhookIT {
 static org.testcontainers.postgresql.PostgreSQLContainer postgres;
 static org.springframework.jdbc.datasource.DriverManagerDataSource source;static String schema;
 @BeforeAll static void database(){
  String url=System.getenv("TEST_DATABASE_URL"),user=System.getenv().getOrDefault("TEST_DATABASE_USER","postgres"),password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","");
  if(url==null){boolean available=org.testcontainers.DockerClientFactory.instance().isDockerAvailable();if(Boolean.getBoolean("requireDockerTests"))assertTrue(available,"Docker required in CI");Assumptions.assumeTrue(available,"Provide Docker or TEST_DATABASE_URL");postgres=new org.testcontainers.postgresql.PostgreSQLContainer("postgres:17.7-alpine");postgres.start();url=postgres.getJdbcUrl();user=postgres.getUsername();password=postgres.getPassword();}
  schema="integration_"+UUID.randomUUID().toString().replace("-","");
  org.flywaydb.core.Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
  source=new org.springframework.jdbc.datasource.DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema,user,password);
 }
 @AfterAll static void close(){if(source!=null)new org.springframework.jdbc.core.JdbcTemplate(source).execute("DROP SCHEMA "+schema+" CASCADE");if(postgres!=null)postgres.stop();}
 PaymentService service;PaymentController controller;String order;
 boolean fulfillmentDown;final List<Map<String,Object>> applied=new CopyOnWriteArrayList<>();
 static final String SECRET="evaluation-secret-for-integration-tests";
 @BeforeEach void fixture(){
  order=UUID.randomUUID().toString();
  var client=new InternalClient(null,"payment"){@Override public Map<String,Object> get(String name,String path){return Json.map("evaluation",true,"total",125,"status","PLACED");}
   @Override public Map<String,Object> post(String name,String path,Object body){if(fulfillmentDown)throw new ApiException(503,"SERVICE_UNAVAILABLE","down");assertEquals("/internal/payments",path);applied.add(Json.object(body));return Map.of();}};
  service=new PaymentService(new JdbcTemplate(source),new DataSourceTransactionManager(source),client,new Cashfree("sandbox","","","2025-01-01"),"http://localhost");controller=new PaymentController(service,client,true,SECRET);
 }
 byte[] event(String eventId){return Json.write(Json.map("id",eventId,"type","payment.succeeded","data",Json.map("order_id",order,"amount",125))).getBytes(StandardCharsets.UTF_8);}
 String signature(byte[] body){String timestamp=Long.toString(System.currentTimeMillis()/1000);byte[] prefix=(timestamp+".").getBytes(StandardCharsets.UTF_8),message=Arrays.copyOf(prefix,prefix.length+body.length);System.arraycopy(body,0,message,prefix.length,body.length);return "t="+timestamp+",v1="+HexFormat.of().formatHex(Signatures.hmac(SECRET,message));}
 int count(String table){return service.db.jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE "+(table.equals("outbox")?"aggregate_id=?":"order_id=?::uuid"),Integer.class,order);}
 @Test void simultaneousReplayProducesExactlyOnePaymentAndOutboxEvent()throws Exception{
  byte[] body=event(UUID.randomUUID().toString());String sig=signature(body);var pool=Executors.newFixedThreadPool(16);var gate=new CountDownLatch(1);var jobs=new ArrayList<Future<?>>();var accepted=new AtomicInteger();
  try{for(int i=0;i<16;i++)jobs.add(pool.submit(()->{try{gate.await();controller.eval(body,sig);accepted.incrementAndGet();}catch(ApiException e){assertEquals("WEBHOOK_REPLAY",e.code);}catch(InterruptedException e){throw new RuntimeException(e);}}));gate.countDown();for(var job:jobs)job.get(30,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
  assertEquals(1,accepted.get());assertEquals(1,count("payments"));assertEquals(1,count("outbox"));
  byte[] duplicate=event(UUID.randomUUID().toString());controller.eval(duplicate,signature(duplicate));assertEquals(1,count("payments"));assertEquals(1,count("outbox"));
 }
 @Test void orderIsPaidBeforeTheProviderIsAnsweredUnderTheQueuedEventId(){
  byte[] body=event(UUID.randomUUID().toString());controller.eval(body,signature(body));
  assertEquals(1,applied.size());assertEquals(order,Json.object(applied.getFirst().get("data")).get("order_id"));
  assertEquals(service.db.one("SELECT id FROM outbox WHERE aggregate_id=?",order).get("id"),applied.getFirst().get("id"));
 }
 @Test void paymentIsKeptForTheOutboxWhenFulfillmentIsDown(){
  fulfillmentDown=true;byte[] body=event(UUID.randomUUID().toString());controller.eval(body,signature(body));
  assertEquals(1,count("payments"));assertEquals(1,count("outbox"));
 }
 @Test void invalidSignatureDoesNotWritePayment(){byte[] body=event("invalid");assertEquals(401,assertThrows(ApiException.class,()->controller.eval(body,"invalid")).status);assertEquals(0,count("payments"));}
 @Test void cancellationBeforePaymentCreatesOnlyOneRefund(){
  service.cancelled(Json.map("id",UUID.randomUUID().toString(),"data",Json.map("order_id",order,"evaluation",true)));
  for(int i=0;i<2;i++){byte[] body=event(UUID.randomUUID().toString());controller.eval(body,signature(body));}
  assertEquals(1,count("payments"));assertEquals(1,count("refunds"));service.processRefunds();
  assertEquals("SUCCEEDED",service.db.one("SELECT status FROM refunds WHERE order_id=?::uuid",order).get("status"));
 }
}
