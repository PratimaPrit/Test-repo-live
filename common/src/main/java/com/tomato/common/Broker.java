package com.tomato.common;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class Broker {
    public static final String EXCHANGE="tomato.events";
    public static TopicExchange exchange(){return new TopicExchange(EXCHANGE,true,false);}
    public static Queue queue(String name){return QueueBuilder.durable(name).quorum().deadLetterExchange("tomato.dead").build();}
    public static Binding bind(Queue queue,String pattern){return BindingBuilder.bind(queue).to(exchange()).with(pattern);}
    public static void publish(RabbitTemplate rabbit,Map<String,Object> row) throws Exception {
        var correlation=new CorrelationData(row.get("id").toString());
        var msg=MessageBuilder.withBody(Json.write(Json.map("id",row.get("id"),"type",row.get("event_type"),"aggregate_id",row.get("aggregate_id"),"data",row.get("payload"))).getBytes(java.nio.charset.StandardCharsets.UTF_8)).setContentType("application/json").setDeliveryMode(MessageDeliveryMode.PERSISTENT).setMessageId(row.get("id").toString()).build();
        rabbit.send(EXCHANGE,row.get("event_type").toString(),msg,correlation);
        if(!correlation.getFuture().get(5,TimeUnit.SECONDS).isAck()||correlation.getReturned()!=null)throw new IllegalStateException("Message not durably routed");
    }
}
