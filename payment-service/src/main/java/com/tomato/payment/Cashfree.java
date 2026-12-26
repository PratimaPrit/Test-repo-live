package com.tomato.payment;

import com.tomato.common.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
public class Cashfree {
 public final String environment,secret;private final String clientId,base,version;private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 public Cashfree(@Value("${CASHFREE_ENV:sandbox}")String environment,@Value("${CASHFREE_CLIENT_ID:}")String clientId,@Value("${CASHFREE_CLIENT_SECRET:}")String secret,@Value("${CASHFREE_API_VERSION:2025-01-01}")String version){this.environment=environment;this.clientId=clientId;this.secret=secret;this.version=version;if(!Set.of("sandbox","production").contains(environment))throw new IllegalArgumentException("CASHFREE_ENV must be sandbox or production");this.base=environment.equals("production")?"https://api.cashfree.com/pg":"https://sandbox.cashfree.com/pg";}
 public void configured(){ApiException.require(!secret.isBlank()&&!clientId.isBlank(),503,"PAYMENT_NOT_CONFIGURED","Cashfree credentials are required for checkout.");}
 public Object call(String method,String path,Object body,String idempotency){configured();var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(20)).header("x-client-id",clientId).header("x-client-secret",secret).header("x-api-version",version).header("Content-Type","application/json");if(idempotency!=null)b.header("x-idempotency-key",idempotency);b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(Json.write(body)));try{var res=http.send(b.build(),HttpResponse.BodyHandlers.ofString());if(res.statusCode()>=400)throw new ApiException(502,"PAYMENT_PROVIDER_ERROR","Payment provider request failed; it can be retried safely.");return Json.MAPPER.readValue(res.body(),Object.class);}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(503,"PAYMENT_PROVIDER_UNAVAILABLE","Payment provider is unavailable; confirmation is pending.");}}
 public Map<String,Object> get(String path){return Json.object(call("GET",path,null,null));}
 public Map<String,Object> post(String path,Object body,String key){return Json.object(call("POST",path,body,key));}
}
