package com.tomato.payment;

import com.tomato.common.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import java.util.*;

@Service
public class PaymentService {
 public final Db db;private final TransactionTemplate tx;private final InternalClient client;public final Cashfree provider;private final String publicUrl;
 public PaymentService(JdbcTemplate jdbc,PlatformTransactionManager tm,InternalClient client,Cashfree provider,@Value("${PUBLIC_BASE_URL:http://localhost:8080}")String publicUrl){db=new Db(jdbc);tx=new TransactionTemplate(tm);this.client=client;this.provider=provider;this.publicUrl=publicUrl;}
 public Map<String,Object> checkout(String id,Actor actor){
  actor.require("customer");Json.id(id);var order=client.get("fulfillment","/internal/orders/"+id);actor.order(order);ApiException.require(!actor.evaluation(),409,"EVALUATION_ORDER","Evaluation orders use the evaluator adapter only.");ApiException.require("PLACED".equals(order.get("status"))&&!"SUCCEEDED".equals(order.get("payment_status")),409,"CHECKOUT_UNAVAILABLE","This order cannot start checkout.");provider.configured();
  var customer=client.get("identity","/internal/actors/"+actor.id());String phone=Json.str(customer.get("phone"));ApiException.require(phone!=null&&phone.matches("[0-9+]{10,15}"),422,"PHONE_REQUIRED","A valid customer phone is required for checkout.");
  db.update("INSERT INTO attempts(order_id,customer_id,amount_paise,provider_order_id,environment) VALUES (?::uuid,?::uuid,?,?,?) ON CONFLICT DO NOTHING",id,actor.id(),Money.paise(order.get("total")),"tomato_"+id,provider.environment);
  var attempt=db.one("SELECT * FROM attempts WHERE order_id=?::uuid",id);ApiException.require(provider.environment.equals(attempt.get("environment")),409,"ENVIRONMENT_MISMATCH","Payment environment cannot change for an existing order.");
  if(attempt.get("session_id")==null){
   var meta=Json.map("return_url",publicUrl+"/checkout/return?order_id="+id,"notify_url",publicUrl+"/api/payments/cashfree/webhook","payment_methods","cc,dc,upi");var details=Json.map("customer_id",actor.id(),"customer_phone",phone);if(customer.get("email")!=null)details.put("customer_email",customer.get("email"));
   var result=provider.post("/orders",Json.map("order_id",attempt.get("provider_order_id"),"order_amount",order.get("total"),"order_currency","INR","customer_details",details,"order_meta",meta),id);
   String session=Json.text(result,"payment_session_id");db.update("UPDATE attempts SET session_id=? WHERE order_id=?::uuid",session,id);attempt.put("session_id",session);
  }
  return Json.map("order_id",id,"payment_session_id",attempt.get("session_id"),"environment",provider.environment,"currency","INR","amount",order.get("total"),"checkout_url",publicUrl+"/checkout");
 }
 public void success(String event,String id,String paymentId,long amount,boolean eval,boolean replayRejected){
  var order=client.get("fulfillment","/internal/orders/"+Json.id(id));ApiException.require(eval==Boolean.TRUE.equals(order.get("evaluation")),409,"ENVIRONMENT_MISMATCH","Webhook cannot target an order in another environment.");ApiException.require(amount==Money.paise(order.get("total")),422,"AMOUNT_MISMATCH","Payment amount does not match the order.");
  var payment=Json.map("order_id",id,"amount",Money.rupees(amount),"evaluation",eval);
  String queued=tx.execute(s->{lock(id);if(db.update("INSERT INTO inbox(id) VALUES (?) ON CONFLICT DO NOTHING",event)==0){if(replayRejected)throw new ApiException(409,"WEBHOOK_REPLAY","This webhook event was already processed.");return null;}
   int inserted=db.update("INSERT INTO payments(order_id,provider_payment_id,amount_paise,evaluation) VALUES (?::uuid,?,?,?) ON CONFLICT(order_id) DO NOTHING",id,paymentId,amount,eval);
   String outbox=inserted==1?db.outbox("payment.succeeded",id,payment):null;
   db.update("UPDATE attempts SET state='SUCCEEDED',checked_at=now() WHERE order_id=?::uuid",id);
   if("CANCELLED".equals(order.get("status")))db.update("INSERT INTO cancellations(order_id,evaluation) VALUES (?::uuid,?) ON CONFLICT DO NOTHING",id,eval);
   ensureRefund(id);return outbox;
  });
  if(queued!=null)applyToOrder(queued,payment);
 }
 /** Marks the order paid before the provider is answered, so the restaurant can accept at once. The outbox still delivers the same event, which fulfillment applies once per ID, and covers a failure here. */
 private void applyToOrder(String event,Map<String,Object> payment){
  try{client.post("fulfillment","/internal/payments",Json.map("id",event,"type","payment.succeeded","data",payment));}
  catch(ApiException e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Payment event {} left to the outbox: {}",event,e.code);}
 }
 public void cancelled(Map<String,Object> event){var data=Json.object(event.get("data"));String id=Json.text(data,"order_id");tx.executeWithoutResult(s->{lock(id);if(db.update("INSERT INTO inbox(id) VALUES (?) ON CONFLICT DO NOTHING","event:"+event.get("id"))==0)return;db.update("INSERT INTO cancellations(order_id,evaluation) VALUES (?::uuid,?) ON CONFLICT DO NOTHING",id,Boolean.TRUE.equals(data.get("evaluation")));ensureRefund(id);});}
 private void ensureRefund(String id){db.update("INSERT INTO refunds(order_id,refund_id,amount_paise,evaluation) SELECT p.order_id,?::uuid,p.amount_paise,p.evaluation FROM payments p JOIN cancellations c ON c.order_id=p.order_id AND c.evaluation=p.evaluation WHERE p.order_id=?::uuid ON CONFLICT DO NOTHING",UUID.randomUUID().toString(),id);}
 private void lock(String id){db.jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,3))",Object.class,id);}
 public void refundUpdate(String event,String id,String refundId,long amount,String status,String reference){tx.executeWithoutResult(s->{lock(id);var r=db.one("SELECT * FROM refunds WHERE order_id=?::uuid AND refund_id=?::uuid FOR UPDATE",id,refundId);ApiException.require(amount==((Number)r.get("amount_paise")).longValue(),422,"AMOUNT_MISMATCH","Refund amount does not match.");if(event!=null&&db.update("INSERT INTO inbox(id) VALUES (?) ON CONFLICT DO NOTHING",event)==0)return;if("SUCCEEDED".equals(r.get("status")))return;db.update("UPDATE refunds SET status=?,provider_reference=?,updated_at=now(),lease_until=NULL,next_attempt_at=now()+interval '1 minute' WHERE order_id=?::uuid",status,reference,id);if(!status.equals(r.get("status")))db.outbox("refund.updated",id,Json.map("order_id",id,"status",status,"evaluation",r.get("evaluation")));});}
 public void reconcile(String id){var a=db.one("SELECT * FROM attempts WHERE order_id=?::uuid",id);ApiException.require(provider.environment.equals(a.get("environment")),409,"ENVIRONMENT_MISMATCH","Payment environment changed.");Object raw=provider.call("GET","/orders/"+a.get("provider_order_id")+"/payments",null,null);if(raw instanceof List<?> payments)for(Object p:payments){var payment=Json.object(p);if("SUCCESS".equals(payment.get("payment_status"))){ApiException.require("INR".equals(payment.get("payment_currency")),422,"CURRENCY_MISMATCH","Payment currency does not match.");String pid=Json.str(payment.get("cf_payment_id"));success("reconcile:"+pid,id,"cashfree:"+pid,Money.paise(payment.get("payment_amount")),false,false);}}db.update("UPDATE attempts SET checked_at=now() WHERE order_id=?::uuid",id);}
 public void processRefunds(){
  var work=tx.execute(s->{var rows=db.rows("SELECT * FROM refunds WHERE status IN ('PENDING','PROCESSING') AND next_attempt_at<=now() AND (lease_until IS NULL OR lease_until<now()) ORDER BY next_attempt_at LIMIT 10 FOR UPDATE SKIP LOCKED");for(var r:rows)db.update("UPDATE refunds SET lease_until=now()+interval '2 minutes',attempts=attempts+1 WHERE order_id=?::uuid",r.get("order_id"));return rows;});
  for(var r:work){String id=r.get("order_id").toString(),refund=r.get("refund_id").toString();long amount=((Number)r.get("amount_paise")).longValue();try{
   if(Boolean.TRUE.equals(r.get("evaluation"))){refundUpdate(null,id,refund,amount,"SUCCEEDED","evaluation:"+refund);continue;}
   var a=db.one("SELECT * FROM attempts WHERE order_id=?::uuid",id);ApiException.require(provider.environment.equals(a.get("environment")),409,"ENVIRONMENT_MISMATCH","Payment environment changed.");String path="/orders/"+a.get("provider_order_id")+"/refunds";Map<String,Object> response;
   if("PROCESSING".equals(r.get("status")))response=provider.get(path+"/"+refund);else response=provider.post(path,Json.map("refund_id",refund,"refund_amount",Money.rupees(amount),"refund_note","Order cancelled before packing"),refund);
   refundUpdate(null,id,refund,amount,refundStatus(Json.str(response.get("refund_status"))),Json.str(response.get("cf_refund_id")));
  }catch(Exception e){db.update("UPDATE refunds SET lease_until=NULL,next_attempt_at=now()+interval '1 minute',last_error=?,updated_at=now() WHERE order_id=?::uuid",e instanceof ApiException a?a.code:"REFUND_RETRY",id);}}
 }
 public static String refundStatus(String status){return switch(status==null?"":status){case "SUCCESS"->"SUCCEEDED";case "CANCELLED","FAILED"->"FAILED";default->"PROCESSING";};}
}
