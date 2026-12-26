package com.tomato.payment;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** The JSON this service reads and writes, as shown in the API docs. Handlers build and check the same fields by name. */
final class ApiSchemas {
 private ApiSchemas(){}
 record CheckoutSession(UUID order_id,String payment_session_id,@Schema(allowableValues={"sandbox","production"}) String environment,String currency,BigDecimal amount,String checkout_url){}
 record PaymentStatus(UUID order_id,@Schema(allowableValues={"PENDING","SUCCEEDED"}) String payment_status,@Schema(allowableValues={"NOT_REQUIRED","PENDING","SUCCEEDED","FAILED"}) String refund_status,List<Payment> payments,List<Refund> refunds){}
 record Payment(BigDecimal amount,String currency,Instant created_at){}
 record Refund(UUID refund_id,String status,Instant updated_at){}
 record PaymentEvent(@Schema(requiredMode=REQUIRED,maxLength=200,description="Each event ID takes effect once",example="evt_1") String id,@Schema(requiredMode=REQUIRED,allowableValues={"payment.succeeded"}) String type,@Schema(requiredMode=REQUIRED) PaymentData data){}
 record PaymentData(@Schema(requiredMode=REQUIRED) UUID order_id,@Schema(requiredMode=REQUIRED,description="INR; must equal the order total",example="250") BigDecimal amount){}
 record Received(boolean received){}
}
