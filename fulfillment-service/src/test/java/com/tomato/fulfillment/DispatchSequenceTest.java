package com.tomato.fulfillment;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class DispatchSequenceTest {
 private Map<String,Object> order(double lat,double lng){return Map.of("pickup_lat",0d,"pickup_lng",0d,"delivery_lat",lat,"delivery_lng",lng);}
 @Test void onlyCombinesOrdersWithinFiveMinuteBudget(){
  assertEquals(0,DispatchService.insertion(List.of(),order(0,.01)));
  assertTrue(DispatchService.insertion(List.of(order(0,.01)),order(0,.0101))>=0);
  assertEquals(-1,DispatchService.insertion(List.of(order(0,.02)),order(0,-.02)));
 }
 @Test void aThirdOrderIsDeliveredWhereItIsOnTheWay(){assertEquals(1,DispatchService.insertion(List.of(order(0,.01),order(0,.02)),order(0,.015)));}
}
