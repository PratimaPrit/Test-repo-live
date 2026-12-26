package com.tomato.identity;
import com.tomato.common.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.mock.web.MockHttpServletRequest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ProvisioningIT {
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
 static class Downstream extends InternalClient {
  boolean unavailable=true;Set<String> created=new HashSet<>();
  Downstream(){super(null,"identity");}
  @Override public Map<String,Object> post(String service,String path,Object body){
   var payload=Json.object(body);created.add(Json.str(payload.get("id")));
   if(unavailable)throw new ApiException(503,"SERVICE_UNAVAILABLE","Simulated lost response after downstream commit");
   return Map.of();
  }
 }
 @Test void lostResponseIsRetriedWithSameIdentityAndAccountStaysInactiveUntilReady(){
  var jdbc=new JdbcTemplate(source);var client=new Downstream();
  var tokens=new Tokens("actor-key-for-testing-at-least-32-characters","internal-key-for-testing-at-least-32-characters");
  var controller=new IdentityController(jdbc,PasswordEncoderFactories.createDelegatingPasswordEncoder(),tokens,client,new DataSourceTransactionManager(source),false);
  var req=new MockHttpServletRequest();req.setAttribute("actor",new Actor(UUID.randomUUID().toString(),"admin",false,null));
  var body=Json.map("role","restaurant","email",UUID.randomUUID()+"@test.example","password","a-long-test-password","lat",12.9,"lng",77.5);
  var first=controller.provision(body,req);assertEquals(202,first.getStatusCode().value());String id=Json.str(Json.object(first.getBody()).get("id"));
  assertFalse(jdbc.queryForObject("SELECT active FROM actors WHERE id=?::uuid",Boolean.class,id));
  assertThrows(ApiException.class,()->controller.login(body));
  assertFalse(jdbc.queryForObject("SELECT payload::text FROM actor_provisioning WHERE actor_id=?::uuid",String.class,id).contains("password"));
  var retry=controller.provision(body,req);assertEquals(id,Json.object(retry.getBody()).get("id"));
  client.unavailable=false;controller.retryProvisioning();
  assertEquals(Set.of(id),client.created);assertTrue(jdbc.queryForObject("SELECT active FROM actors WHERE id=?::uuid",Boolean.class,id));
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM actor_provisioning WHERE actor_id=?::uuid",Integer.class,id));
  assertEquals(id,controller.login(body).get("id"));
 }
 @Test void invalidProvisioningDoesNotInsertAnAccount(){
  var jdbc=new JdbcTemplate(source);var controller=new IdentityController(jdbc,PasswordEncoderFactories.createDelegatingPasswordEncoder(),null,new Downstream(),new DataSourceTransactionManager(source),false);
  var req=new MockHttpServletRequest();req.setAttribute("actor",new Actor("admin","admin",false,null));String email=UUID.randomUUID()+"@test.example";
  assertThrows(ApiException.class,()->controller.provision(Json.map("role","restaurant","email",email,"password","a-long-test-password"),req));
  assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM actors WHERE email=?",Integer.class,email));
 }
}
