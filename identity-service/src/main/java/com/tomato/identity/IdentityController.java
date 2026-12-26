package com.tomato.identity;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import java.util.*;
import java.time.*;
import java.security.*;

@RestController
public class IdentityController {
 private final Db db; private final PasswordEncoder passwords; private final Tokens tokens; private final InternalClient client; private final TransactionTemplate tx;
 private final boolean evalEnabled;
 public IdentityController(JdbcTemplate jdbc,PasswordEncoder passwords,Tokens tokens,InternalClient client,PlatformTransactionManager manager,@Value("${ENABLE_EVAL_HOOKS:false}")boolean evalEnabled){this.db=new Db(jdbc);this.passwords=passwords;this.tokens=tokens;this.client=client;this.tx=new TransactionTemplate(manager);this.evalEnabled=evalEnabled;}
 @Bean ApplicationRunner bootstrap(@Value("${BOOTSTRAP_ADMIN_EMAIL:}")String email,@Value("${BOOTSTRAP_ADMIN_PASSWORD:}")String password){return args->{if(!email.isBlank()&&!password.isBlank()){validatePassword(password);db.update("INSERT INTO actors(id,email,password_hash,role) VALUES (?::uuid,?,?,'admin') ON CONFLICT(email) DO NOTHING",UUID.randomUUID().toString(),email.toLowerCase(Locale.ROOT),passwords.encode(password));}};}
 @Operation(summary="Register a customer")
 @ApiResponse(responseCode="201",description="Registered and signed in",content=@Content(schema=@Schema(implementation=ApiSchemas.Credentials.class)))
 @PostMapping("/api/auth/register") ResponseEntity<?> register(@RequestBody @Schema(implementation=ApiSchemas.Register.class) Map<String,Object> body){
  if(body.containsKey("role")&&!"customer".equals(body.get("role")))throw new ApiException(403,"FORBIDDEN","Only customers may self-register.");
  var actor=create(body,"customer",false);return ResponseEntity.status(201).body(credentials(actor));
 }
 @Operation(summary="Sign in")
 @ApiResponse(responseCode="200",description="Signed in",content=@Content(schema=@Schema(implementation=ApiSchemas.Credentials.class)))
 @PostMapping("/api/auth/login") Map<String,Object> login(@RequestBody @Schema(implementation=ApiSchemas.Login.class) Map<String,Object> body){
  String email=Json.text(body,"email").toLowerCase(Locale.ROOT), password=Json.text(body,"password");
  var found=db.rows("SELECT * FROM actors WHERE email=? AND active=true AND evaluation=false",email);
  if(found.isEmpty()||!passwords.matches(password,Json.str(found.getFirst().get("password_hash"))))throw new ApiException(401,"INVALID_CREDENTIALS","Email or password is incorrect.");
  return credentials(found.getFirst());
 }
 @Operation(summary="Exchange a refresh token; each works once")
 @ApiResponse(responseCode="200",description="New tokens",content=@Content(schema=@Schema(implementation=ApiSchemas.Credentials.class)))
 @PostMapping("/api/auth/refresh") Map<String,Object> refresh(@RequestBody @Schema(implementation=ApiSchemas.RefreshToken.class) Map<String,Object> body){return tx.execute(s->{
  String hash=hash(Json.text(body,"refresh_token")); var rows=db.rows("SELECT * FROM refresh_sessions WHERE token_hash=? AND NOT revoked AND expires_at>clock_timestamp() FOR UPDATE",hash);
  if(rows.isEmpty())throw new ApiException(401,"INVALID_REFRESH_TOKEN","Refresh token is expired or revoked.");
  db.update("UPDATE refresh_sessions SET revoked=true WHERE token_hash=?",hash);
  return credentials(db.one("SELECT * FROM actors WHERE id=?::uuid AND active=true",rows.getFirst().get("actor_id")));
 });}
 @Operation(summary="Revoke a refresh token")
 @ApiResponse(responseCode="204",description="Revoked",content=@Content)
 @PostMapping("/api/auth/logout") ResponseEntity<?> logout(@RequestBody @Schema(implementation=ApiSchemas.RefreshToken.class) Map<String,Object> body){db.update("UPDATE refresh_sessions SET revoked=true WHERE token_hash=?",hash(Json.text(body,"refresh_token")));return ResponseEntity.noContent().build();}
 @Operation(summary="Create a restaurant or rider account")
 @ApiResponse(responseCode="201",description="Ready to use",content=@Content(schema=@Schema(implementation=ApiSchemas.Provisioned.class)))
 @ApiResponse(responseCode="202",description="Created; being set up",content=@Content(schema=@Schema(implementation=ApiSchemas.Provisioned.class)))
 @PostMapping("/api/admin/actors") ResponseEntity<?> provision(@RequestBody @Schema(implementation=ApiSchemas.NewActor.class) Map<String,Object> body,HttpServletRequest req){
  Actor.from(req).require("admin");String role=Json.text(body,"role");
  ApiException.require(Set.of("restaurant","rider").contains(role),400,"INVALID_ROLE","Choose restaurant or rider.");
  validateProvisioning(body,role);
  String email=Json.text(body,"email").toLowerCase(Locale.ROOT);
  var actor=tx.execute(status->{
   db.jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,4))",Object.class,email);
   var existing=db.rows("SELECT * FROM actors WHERE email=?",email);
   if(!existing.isEmpty()){
    var found=existing.getFirst();var pending=db.rows("SELECT payload FROM actor_provisioning WHERE actor_id=?::uuid",found.get("id"));
    ApiException.require(!pending.isEmpty()&&role.equals(found.get("role"))&&passwords.matches(Json.text(body,"password"),Json.str(found.get("password_hash"))),409,"CONFLICT","An account already exists for this email.");
    var payload=Json.object(pending.getFirst().get("payload"));
    for(String field:role.equals("rider")?List.of("capacity"):List.of("lat","lng")){
     double requested=role.equals("rider")?Json.integer(body,field,2,1,10):Json.number(body,field,field.equals("lat")?-85:-180,field.equals("lat")?85:180);
     ApiException.require(((Number)payload.get(field)).doubleValue()==requested,409,"CONFLICT","Pending provisioning details differ.");
    }
    return found;
   }
   var created=create(body,role,false);db.update("UPDATE actors SET active=false WHERE id=?::uuid",created.get("id"));
   var payload=provisioningPayload(created,body);
   db.update("INSERT INTO actor_provisioning(actor_id,payload) VALUES (?::uuid,?::jsonb)",created.get("id"),Json.write(payload));return created;
  });
  boolean ready=completeProvisioning(Json.str(actor.get("id")));
  return ResponseEntity.status(ready?201:202).body(Json.map("id",actor.get("id"),"role",role,"provisioning_status",ready?"READY":"PENDING"));
 }
 static void validateProvisioning(Map<String,Object> body,String role){
  if(role.equals("rider"))Json.integer(body,"capacity",2,1,10);
  else {Json.number(body,"lat",-85,85);Json.number(body,"lng",-180,180);}
 }
 private Map<String,Object> provisioningPayload(Map<String,Object> actor,Map<String,Object> body){
  var payload=Json.map("id",actor.get("id"),"role",actor.get("role"),"evaluation",actor.get("evaluation"));
  if("rider".equals(actor.get("role")))payload.put("capacity",Json.integer(body,"capacity",2,1,10));
  else {payload.put("lat",Json.number(body,"lat",-85,85));payload.put("lng",Json.number(body,"lng",-180,180));}
  return payload;
 }
 private boolean completeProvisioning(String id){
  var jobs=db.rows("SELECT payload FROM actor_provisioning WHERE actor_id=?::uuid",id);if(jobs.isEmpty())return true;
  try {client.post("fulfillment","/internal/actors",Json.object(jobs.getFirst().get("payload")));}
  catch(ApiException e){return false;}
  tx.executeWithoutResult(status->{db.update("UPDATE actors SET active=true WHERE id=?::uuid",id);db.update("DELETE FROM actor_provisioning WHERE actor_id=?::uuid",id);});return true;
 }
 @org.springframework.scheduling.annotation.Scheduled(fixedDelay=5000) void retryProvisioning(){
  for(var job:db.rows("SELECT actor_id FROM actor_provisioning ORDER BY created_at LIMIT 50")){
   try{completeProvisioning(Json.str(job.get("actor_id")));}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Actor provisioning deferred: {}",e.getClass().getSimpleName());}
  }
 }
 @GetMapping("/internal/actors/{id}") Map<String,Object> actor(@PathVariable String id){Json.id(id);var a=db.one("SELECT id,email,phone,role,evaluation,active FROM actors WHERE id=?::uuid",id);return a;}
 @Operation(summary="Create test actors with tokens; riders start online near the given point")
 @ApiResponse(responseCode="200",description="The actors",content=@Content(schema=@Schema(implementation=ApiSchemas.EvalActors.class)))
 @PostMapping("/api/eval/actors") Map<String,Object> eval(@RequestBody @Schema(implementation=ApiSchemas.EvalRequest.class) Map<String,Object> body){
  ApiException.require(evalEnabled,404,"NOT_FOUND","Endpoint not found.");
  var near=Json.object(body,"near");double lat=Json.number(near,"lat",-84.9,84.9),lng=Json.number(near,"lng",-179,179);
  int capacity=Json.integer(body,"rider_capacity",2,1,10);var result=new LinkedHashMap<String,Object>();
  for(String role:List.of("rider","restaurant","customer")){
   String plural=role+"s";int count=Json.integer(body,plural,0,0,1000);var list=new ArrayList<Map<String,Object>>();
   for(int i=0;i<count;i++){
    String id=UUID.randomUUID().toString();db.update("INSERT INTO actors(id,role,evaluation) VALUES (?::uuid,?,true)",id,role);
    var fixture=Json.map("id",id,"role",role,"evaluation",true,"capacity",capacity,"lat",lat+(i%10)*0.0001,"lng",lng+(i/10%10)*0.0001);
    if(!role.equals("customer"))seedFulfillment(fixture,fixture);
    if(role.equals("rider"))client.post("location","/internal/riders/"+id+"/location",fixture);
    var out=Json.map("id",id,"token",tokens.actor(id,role,true,7200));if(role.equals("rider"))out.put("capacity",capacity);list.add(out);
   }result.put(plural,list);
  }return result;
 }
 private Map<String,Object> create(Map<String,Object> body,String role,boolean evaluation){
  String email=Json.text(body,"email").toLowerCase(Locale.ROOT), password=Json.text(body,"password");validatePassword(password);
  ApiException.require(email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")&&email.length()<=254,400,"INVALID_EMAIL","Invalid email.");
  String phone=Json.str(body.get("phone"));if(phone!=null)ApiException.require(phone.matches("[0-9+]{10,16}"),400,"INVALID_PHONE","Invalid phone number.");
  String id=UUID.randomUUID().toString();db.update("INSERT INTO actors(id,email,password_hash,phone,role,evaluation) VALUES (?::uuid,?,?,?,?,?)",id,email,passwords.encode(password),phone,role,evaluation);
  return Json.map("id",id,"role",role,"evaluation",evaluation);
 }
 private void seedFulfillment(Map<String,Object> actor,Map<String,Object> body){
  var b=new LinkedHashMap<>(body);b.remove("password");b.put("id",actor.get("id"));b.put("role",actor.get("role"));b.put("evaluation",actor.get("evaluation"));
  if("rider".equals(actor.get("role")))b.put("capacity",Json.integer(body,"capacity",2,1,10));
  else {Json.number(b,"lat",-85,85);Json.number(b,"lng",-180,180);}
  client.post("fulfillment","/internal/actors",b);
 }
 private Map<String,Object> credentials(Map<String,Object> actor){
  String id=Json.str(actor.get("id")),role=Json.str(actor.get("role"));boolean eval=Boolean.TRUE.equals(actor.get("evaluation"));
  byte[] bytes=new byte[48];new SecureRandom().nextBytes(bytes);String refresh=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  db.update("INSERT INTO refresh_sessions(token_hash,actor_id,expires_at) VALUES (?,?::uuid,clock_timestamp()+interval '7 days')",hash(refresh),id);
  return Json.map("access_token",tokens.actor(id,role,eval,900),"refresh_token",refresh,"expires_in",900,"id",id,"role",role);
 }
 private static void validatePassword(String p){ApiException.require(p.length()>=12&&p.length()<=72,400,"INVALID_PASSWORD","Password must contain 12 to 72 characters.");}
 private static String hash(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
