package com.tomato.payment;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@RestController
public class PaymentController {
 private final PaymentService payments;private final InternalClient client;private final boolean eval;private final String evalSecret;
 public PaymentController(PaymentService payments,InternalClient client,@Value("${EVAL_ENABLED:false}")boolean eval,@Value("${EVAL_WEBHOOK_SECRET:}")String secret){this.payments=payments;this.client=client;this.eval=eval;this.evalSecret=secret;if(eval&&secret.isBlank())throw new IllegalArgumentException("EVAL_WEBHOOK_SECRET is required when evaluation is enabled");}
 @Operation(summary="Start a Cashfree checkout")
 @ApiResponse(responseCode="200",description="The checkout session",content=@Content(schema=@Schema(implementation=ApiSchemas.CheckoutSession.class)))
 @PostMapping({"/api/orders/{id}/payments","/api/orders/{id}/payment-session"}) Map<String,Object> session(@PathVariable String id,HttpServletRequest req){return payments.checkout(id,Actor.from(req));}
 @Operation(summary="Payment and refund state of an order")
 @ApiResponse(responseCode="200",description="The state",content=@Content(schema=@Schema(implementation=ApiSchemas.PaymentStatus.class)))
 @GetMapping("/api/orders/{id}/payment") Map<String,Object> status(@PathVariable String id,HttpServletRequest req){var o=client.get("fulfillment","/internal/orders/"+Json.id(id));Actor.from(req).order(o);var rows=payments.db.rows("SELECT amount_paise,created_at FROM payments WHERE order_id=?::uuid",id).stream().map(p->Json.map("amount",Money.rupees(p.get("amount_paise")),"currency","INR","created_at",p.get("created_at"))).toList();return Json.map("order_id",id,"payment_status",o.get("payment_status"),"refund_status",o.get("refund_status"),"payments",rows,"refunds",payments.db.rows("SELECT refund_id,status,updated_at FROM refunds WHERE order_id=?::uuid",id));}
 @Operation(summary="Mock payment provider webhook",description="X-Signature is t=<unix seconds>,v1=<hex HMAC-SHA256(secret, \"<t>.<raw body>\")>, at most 300 seconds old. An event ID that was already applied gets a 409. After a 200 the restaurant can accept the order.")
 @ApiResponse(responseCode="200",description="Payment applied",content=@Content(schema=@Schema(implementation=ApiSchemas.Received.class)))
 @PostMapping("/api/payments/webhook") Map<String,Object> eval(@RequestBody @Schema(implementation=ApiSchemas.PaymentEvent.class) byte[] body,@RequestHeader(value="X-Signature",defaultValue="")String signature){ApiException.require(eval,404,"NOT_FOUND","Endpoint is disabled.");Signatures.evaluation(signature,body,evalSecret,System.currentTimeMillis()/1000);var event=Json.read(new String(body,StandardCharsets.UTF_8));String eventId=Json.text(event,"id");ApiException.require(eventId.length()<=200,400,"INVALID_INPUT","Event ID is too long.");ApiException.require("payment.succeeded".equals(event.get("type")),400,"INVALID_EVENT","Unsupported payment event.");var data=Json.object(event,"data");payments.success("eval:"+eventId,Json.id(data,"order_id"),"eval:"+eventId,Money.paise(data,"amount"),true,true);return Json.map("received",true);}
 @Operation(summary="Cashfree webhook, processed in the background")
 @ApiResponse(responseCode="200",description="Event stored",content=@Content(schema=@Schema(implementation=ApiSchemas.Received.class)))
 @PostMapping("/api/payments/cashfree/webhook") Map<String,Object> cashfree(@RequestBody byte[] body,@RequestHeader(value="x-webhook-timestamp",defaultValue="")String timestamp,@RequestHeader(value="x-webhook-signature",defaultValue="")String signature){payments.provider.configured();Signatures.cashfree(timestamp,signature,body,payments.provider.secret,System.currentTimeMillis());var payload=Json.read(new String(body,StandardCharsets.UTF_8));try{String key="cashfree:"+payments.provider.environment+":"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));payments.db.update("INSERT INTO webhook_jobs(id,payload,environment) VALUES (?,?::jsonb,?) ON CONFLICT DO NOTHING",key,Json.write(payload),payments.provider.environment);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}return Json.map("received",true);}
}
