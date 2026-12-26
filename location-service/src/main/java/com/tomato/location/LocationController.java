package com.tomato.location;

import com.tomato.common.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.data.geo.*;
import org.springframework.scheduling.annotation.Scheduled;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.*;

@RestController
public class LocationController {
 private final StringRedisTemplate redis;
 private static String scope(boolean eval){return eval?"{eval}":"{live}";}
 private final DefaultRedisScript<Long> update=new DefaultRedisScript<>("local t=redis.call('TIME'); local now=t[1]*1000+math.floor(t[2]/1000); local old=redis.call('HGET',KEYS[1],'recorded'); if ARGV[5]~='' and old and tonumber(ARGV[5])<tonumber(old) then return 0 end; local session=redis.call('HGET',KEYS[1],'session'); local seq=redis.call('HGET',KEYS[1],'sequence'); if ARGV[6]~='' and session==ARGV[6] and seq and tonumber(ARGV[7])<=tonumber(seq) then return 0 end; redis.call('HSET',KEYS[1],'lat',ARGV[2],'lng',ARGV[3],'seen',now,'evaluation',ARGV[4]); if ARGV[5]~='' then redis.call('HSET',KEYS[1],'recorded',ARGV[5]) end; if ARGV[6]~='' then redis.call('HSET',KEYS[1],'session',ARGV[6],'sequence',ARGV[7]) end; redis.call('EXPIRE',KEYS[1],86400); redis.call('GEOADD',KEYS[2],ARGV[3],ARGV[2],ARGV[1]); redis.call('ZADD',KEYS[3],now,ARGV[1]); return now",Long.class);
 public LocationController(StringRedisTemplate redis){this.redis=redis;}
 @Operation(summary="Report the position of a rider, every 5 seconds; after 60 silent seconds the rider is offline")
 @ApiResponse(responseCode="200",description="Position stored",content=@Content(schema=@Schema(implementation=ApiSchemas.Received.class)))
 @PostMapping("/api/riders/{id}/location") Map<String,Object> ping(@PathVariable String id,@RequestBody @Schema(implementation=ApiSchemas.Ping.class) Map<String,Object> body,HttpServletRequest request){var a=Actor.from(request);a.require("rider");a.self(id);return save(id,a.evaluation(),body);}
 @PostMapping("/internal/riders/{id}/location") Map<String,Object> seed(@PathVariable String id,@RequestBody Map<String,Object> body){return save(id,Boolean.TRUE.equals(body.get("evaluation")),body);}
 private Map<String,Object> save(String id,boolean eval,Map<String,Object> body){
  Json.id(id);double lat=Json.number(body,"lat",-85.05112878,85.05112878),lng=Json.number(body,"lng",-180,180);String recorded="",session=Json.optionalText(body,"session_id","",128);String sequence="0";
  if(body.get("recorded_at")!=null){try{long time=Instant.parse(body.get("recorded_at").toString()).toEpochMilli();ApiException.require(time<=System.currentTimeMillis()+30000,400,"INVALID_TIMESTAMP","Location timestamp is in the future.");recorded=Long.toString(time);}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(400,"INVALID_TIMESTAMP","Invalid recorded_at timestamp.");}}
  if(!session.isEmpty())sequence=Integer.toString(Json.integer(body,"sequence",0,0,Integer.MAX_VALUE));
  String s=scope(eval);Long seen=redis.execute(update,List.of("loc:"+s+":"+id,"geo:"+s,"seen:"+s),id,Double.toString(lat),Double.toString(lng),Boolean.toString(eval),recorded,session,sequence);
  ApiException.require(seen!=null&&seen>0,409,"STALE_LOCATION","A newer location has already been received.");
  var data=Json.map("rider_id",id,"lat",lat,"lng",lng,"observed_at",Instant.ofEpochMilli(seen).toString(),"evaluation",eval);
  redis.convertAndSend("tracking.locations",Json.write(data));return Json.map("rider_id",id,"received_at",data.get("observed_at"),"online",true);
 }
 @GetMapping("/internal/riders/{id}/location") Map<String,Object> get(@PathVariable String id,@RequestParam(defaultValue="false")boolean evaluation){Json.id(id);return read(id,evaluation);}
 private Map<String,Object> read(String id,boolean eval){var h=redis.opsForHash().entries("loc:"+scope(eval)+":"+id);if(h.isEmpty())return Json.map("rider_id",id,"online",false,"stale",true);long seen=Long.parseLong(h.get("seen").toString());return Json.map("rider_id",id,"lat",Double.parseDouble(h.get("lat").toString()),"lng",Double.parseDouble(h.get("lng").toString()),"observed_at",Instant.ofEpochMilli(seen).toString(),"online",System.currentTimeMillis()-seen<60000,"stale",System.currentTimeMillis()-seen>=60000);}
 @GetMapping("/internal/candidates") Map<String,Object> candidates(@RequestParam double lat,@RequestParam double lng,@RequestParam double radius,@RequestParam(defaultValue="false")boolean evaluation){
  ApiException.require(radius>0&&radius<=50&&Double.isFinite(lat)&&Double.isFinite(lng)&&lat>=-85.05112878&&lat<=85.05112878&&lng>=-180&&lng<=180,400,"INVALID_RADIUS","Invalid candidate search.");
  var hits=redis.opsForGeo().search("geo:"+scope(evaluation),GeoReference.fromCoordinate(lng,lat),new Distance(radius,Metrics.KILOMETERS),RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending().limit(10000));var result=new ArrayList<Map<String,Object>>();
  if(hits!=null)for(var hit:hits){var point=read(hit.getContent().getName(),evaluation);if(Boolean.TRUE.equals(point.get("online"))){point.put("distance_km",hit.getDistance().getValue());result.add(point);}}
  return Json.map("riders",result);
 }
 @Scheduled(fixedDelay=30000) void prune(){try{for(boolean eval:List.of(false,true)){String s=scope(eval);var ids=redis.opsForZSet().rangeByScore("seen:"+s,0,System.currentTimeMillis()-60000);if(ids!=null&&!ids.isEmpty()){redis.execute(new DefaultRedisScript<>("for _,id in ipairs(ARGV) do local seen=redis.call('ZSCORE',KEYS[2],id); local t=redis.call('TIME'); if seen and tonumber(seen)<t[1]*1000-60000 then redis.call('ZREM',KEYS[1],id); redis.call('ZREM',KEYS[2],id) end end; return 1",Long.class),List.of("geo:"+s,"seen:"+s),ids.toArray());}}}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Location cleanup deferred: {}",e.getClass().getSimpleName());}}
}
