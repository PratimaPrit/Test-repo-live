package com.tomato.common;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
public class InternalClient {
    private final Tokens tokens; private final String source;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final Map<String,Integer> PORTS=Map.of("identity",8081,"fulfillment",8082,"payment",8083,"location",8084,"tracking",8085,"support",8086);
    public InternalClient(Tokens tokens,@Value("${spring.application.name}")String source){this.tokens=tokens;this.source=source;}
    public Map<String,Object> get(String service,String path){return call(service,"GET",path,null);}
    public Map<String,Object> post(String service,String path,Object body){return call(service,"POST",path,body);}
    public Map<String,Object> call(String service,String method,String path,Object body){
        String base=System.getenv().getOrDefault(service.toUpperCase()+"_URL","http://localhost:"+PORTS.get(service));
        var request=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(8)).header("Authorization","Bearer "+tokens.internal(source,service)).header("Content-Type","application/json").method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(Json.write(body))).build();
        try { var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            Map<String,Object> data=response.body().isBlank()?Map.of():Json.read(response.body());
            if(response.statusCode()>=400) { var e=Json.object(data.getOrDefault("error",Map.of()));throw new ApiException(response.statusCode(),Json.str(e.getOrDefault("code","UPSTREAM_ERROR")),Json.str(e.getOrDefault("message","Dependent service failed."))); }
            return data;
        }catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(503,"SERVICE_UNAVAILABLE","Dependent service is unavailable.");}
    }
}
