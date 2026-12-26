package com.tomato.payment;

import com.tomato.common.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@RestController
public class PaymentController {
 private final PaymentService payments;private final InternalClient client;private final boolean eval;private final String evalSecret;
 public PaymentController(PaymentService payments,InternalClient client,@Value("${EVAL_ENABLED:false}")boolean eval,@Value("${EVAL_WEBHOOK_SECRET:}")String secret){this.payments=payments;this.client=client;this.eval=eval;this.evalSecret=secret;if(eval&&secret.isBlank())throw new IllegalArgumentException("EVAL_WEBHOOK_SECRET is required when evaluation is enabled");}
 @PostMapping({"/api/orders/{id}/payments","/api/orders/{id}/payment-session"}) Map<String,Object> session(@PathVariable String id,HttpServletRequest req){return payments.checkout(id,Actor.from(req));}
 @GetMapping("/api/orders/{id}/payment") Map<String,Object> status(@PathVariable String id,HttpServletRequest req){var o=client.get("fulfillment","/internal/orders/"+Json.id(id));Actor.from(req).order(o);var rows=payments.db.rows("SELECT amount_paise,created_at FROM payments WHERE order_id=?::uuid",id).stream().map(p->Json.map("amount",Money.rupees(p.get("amount_paise")),"currency","INR","created_at",p.get("created_at"))).toList();return Json.map("order_id",id,"payment_status",o.get("payment_status"),"refund_status",o.get("refund_status"),"payments",rows,"refunds",payments.db.rows("SELECT refund_id,status,updated_at FROM refunds WHERE order_id=?::uuid",id));}
 @PostMapping("/api/payments/webhook") Map<String,Object> eval(@RequestBody byte[] body,@RequestHeader(value="X-Signature",defaultValue="")String signature){ApiException.require(eval,404,"NOT_FOUND","Endpoint is disabled.");Signatures.evaluation(signature,body,evalSecret,System.currentTimeMillis()/1000);var event=Json.read(new String(body,StandardCharsets.UTF_8));String eventId=Json.text(event,"id");ApiException.require(eventId.length()<=200,400,"INVALID_INPUT","Event ID is too long.");ApiException.require("payment.succeeded".equals(event.get("type")),400,"INVALID_EVENT","Unsupported payment event.");var data=Json.object(event.get("data"));payments.success("eval:"+eventId,Json.text(data,"order_id"),"eval:"+eventId,Money.paise(data.get("amount")),true,true);return Json.map("received",true);}
 @PostMapping("/api/payments/cashfree/webhook") Map<String,Object> cashfree(@RequestBody byte[] body,@RequestHeader(value="x-webhook-timestamp",defaultValue="")String timestamp,@RequestHeader(value="x-webhook-signature",defaultValue="")String signature){payments.provider.configured();Signatures.cashfree(timestamp,signature,body,payments.provider.secret,System.currentTimeMillis());var payload=Json.read(new String(body,StandardCharsets.UTF_8));try{String key="cashfree:"+payments.provider.environment+":"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));payments.db.update("INSERT INTO webhook_jobs(id,payload,environment) VALUES (?,?::jsonb,?) ON CONFLICT DO NOTHING",key,Json.write(payload),payments.provider.environment);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}return Json.map("received",true);}
}
