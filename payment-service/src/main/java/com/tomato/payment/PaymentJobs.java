package com.tomato.payment;

import com.tomato.common.*;
import org.springframework.context.annotation.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Configuration
class PaymentMessaging {
 @Bean TopicExchange events(){return Broker.exchange();}
 @Bean Declarables queues(){var q=Broker.queue("payments.cancellations");var dead=new FanoutExchange("tomato.dead",true,false);var dlq=new Queue("tomato.dead.payments",true);return new Declarables(q,dead,dlq,Broker.bind(q,"order.cancelled"),BindingBuilder.bind(dlq).to(dead));}
}
@Component
public class PaymentJobs {
 private final PaymentService payments;private final RabbitTemplate rabbit;
 public PaymentJobs(PaymentService payments,RabbitTemplate rabbit){this.payments=payments;this.rabbit=rabbit;}
 @RabbitListener(queues="payments.cancellations") void cancellation(Message msg){payments.cancelled(Json.read(new String(msg.getBody(),StandardCharsets.UTF_8)));}
 @Scheduled(fixedDelay=250) void publish(){for(var e:payments.db.rows("SELECT * FROM outbox WHERE published_at IS NULL ORDER BY created_at LIMIT 50")){try{Broker.publish(rabbit,e);payments.db.update("UPDATE outbox SET published_at=now() WHERE id=?::uuid",e.get("id"));}catch(Exception ex){break;}}}
 @Scheduled(fixedDelay=1000) void webhooks(){var jobs=payments.db.rows("UPDATE webhook_jobs SET lease_until=now()+interval '2 minutes',attempts=attempts+1 WHERE id IN (SELECT id FROM webhook_jobs WHERE processed_at IS NULL AND next_attempt_at<=now() AND (lease_until IS NULL OR lease_until<now()) ORDER BY received_at LIMIT 10 FOR UPDATE SKIP LOCKED) RETURNING *");for(var job:jobs){try{ApiException.require(payments.provider.environment.equals(job.get("environment")),409,"ENVIRONMENT_MISMATCH","Webhook environment changed.");process(Json.str(job.get("id")),Json.object(job.get("payload")));payments.db.update("UPDATE webhook_jobs SET processed_at=now(),lease_until=NULL WHERE id=?",job.get("id"));}catch(Exception e){payments.db.update("UPDATE webhook_jobs SET lease_until=NULL,next_attempt_at=now()+interval '1 minute',last_error=? WHERE id=?",e instanceof ApiException a?a.code:"PROCESSING_ERROR",job.get("id"));}}}
 private void process(String key,Map<String,Object> event){String type=Json.text(event,"type");if(!type.equals("PAYMENT_SUCCESS_WEBHOOK")&&!type.equals("REFUND_STATUS_WEBHOOK"))return;var data=Json.object(event.get("data"));if(type.equals("PAYMENT_SUCCESS_WEBHOOK")){var o=Json.object(data.get("order"));var p=Json.object(data.get("payment"));var attempt=payments.db.one("SELECT * FROM attempts WHERE provider_order_id=? AND environment=?",Json.text(o,"order_id"),payments.provider.environment);ApiException.require("SUCCESS".equals(p.get("payment_status"))&&"INR".equals(o.get("order_currency")),422,"INVALID_PAYMENT","Payment is not a successful INR payment.");long amount=Money.paise(p.get("payment_amount"));ApiException.require(amount==Money.paise(o.get("order_amount"))&&amount==((Number)attempt.get("amount_paise")).longValue(),422,"AMOUNT_MISMATCH","Payment amount does not match.");String pid=Json.str(p.get("cf_payment_id"));ApiException.require(pid!=null&&!pid.isBlank(),400,"INVALID_PAYMENT","Provider payment ID is required.");payments.success(key,Json.str(attempt.get("order_id")),"cashfree:"+pid,amount,false,false);}else{var r=Json.object(data.get("refund"));var a=payments.db.one("SELECT * FROM attempts WHERE provider_order_id=? AND environment=?",Json.text(r,"order_id"),payments.provider.environment);ApiException.require("INR".equals(r.get("refund_currency")),422,"CURRENCY_MISMATCH","Refund currency does not match.");payments.refundUpdate(key,Json.str(a.get("order_id")),Json.text(r,"refund_id"),Money.paise(r.get("refund_amount")),PaymentService.refundStatus(Json.text(r,"refund_status")),Json.str(r.get("cf_refund_id")));}}
 @Scheduled(fixedDelay=5000) void refunds(){payments.processRefunds();}
 @Scheduled(fixedDelay=30000) void reconciliation(){if(payments.provider.secret.isBlank())return;for(var a:payments.db.rows("SELECT order_id FROM attempts WHERE state='PENDING' AND (checked_at IS NULL OR checked_at<now()-interval '1 minute') ORDER BY checked_at NULLS FIRST LIMIT 10")){try{payments.reconcile(Json.str(a.get("order_id")));}catch(Exception e){payments.db.update("UPDATE attempts SET checked_at=now() WHERE order_id=?::uuid",a.get("order_id"));}}}
}
