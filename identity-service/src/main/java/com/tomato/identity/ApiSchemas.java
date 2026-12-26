package com.tomato.identity;

import com.tomato.common.Docs.Point;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.*;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** The JSON this service reads and writes, as shown in the API docs. Handlers build and check the same fields by name. */
final class ApiSchemas {
 private ApiSchemas(){}
 record Register(@Schema(requiredMode=REQUIRED,example="asha@example.com") String email,@Schema(requiredMode=REQUIRED,minLength=12,maxLength=72) String password,@Schema(description="10 to 16 digits; needed for Cashfree checkout") String phone){}
 record Login(@Schema(requiredMode=REQUIRED) String email,@Schema(requiredMode=REQUIRED) String password){}
 record RefreshToken(@Schema(requiredMode=REQUIRED) String refresh_token){}
 record Credentials(@Schema(description="Bearer token for every other endpoint") String access_token,String refresh_token,@Schema(description="Seconds",example="900") int expires_in,UUID id,@Schema(allowableValues={"customer","restaurant","rider","admin"}) String role){}
 record NewActor(@Schema(requiredMode=REQUIRED,allowableValues={"restaurant","rider"}) String role,@Schema(requiredMode=REQUIRED) String email,@Schema(requiredMode=REQUIRED,minLength=12,maxLength=72) String password,String phone,@Schema(description="Riders: orders carried at once",minimum="1",maximum="10",defaultValue="2") Integer capacity,@Schema(description="Restaurants: required") Double lat,@Schema(description="Restaurants: required") Double lng){}
 record Provisioned(UUID id,String role,@Schema(allowableValues={"READY","PENDING"}) String provisioning_status){}
 record EvalRequest(@Schema(minimum="0",maximum="1000",example="100") int riders,@Schema(minimum="0",maximum="1000",example="5") int restaurants,@Schema(minimum="0",maximum="1000",example="50") int customers,@Schema(requiredMode=REQUIRED) Point near,@Schema(minimum="1",maximum="10",defaultValue="2",example="2") int rider_capacity){}
 record EvalActors(List<EvalRider> riders,List<EvalActor> restaurants,List<EvalActor> customers){}
 record EvalRider(UUID id,String token,int capacity){}
 record EvalActor(UUID id,String token){}
}
