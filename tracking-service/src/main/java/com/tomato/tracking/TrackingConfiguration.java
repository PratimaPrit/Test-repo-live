package com.tomato.tracking;

import com.tomato.common.*;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.http.server.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.data.redis.listener.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import java.util.Map;
import java.nio.charset.StandardCharsets;

@Configuration @EnableWebSocket
public class TrackingConfiguration implements WebSocketConfigurer {
 private final ObjectProvider<TrackingGateway> gateway;private final String[] origins;
 public TrackingConfiguration(ObjectProvider<TrackingGateway> gateway,@Value("${ALLOWED_ORIGINS:http://localhost:8080}")String origins){this.gateway=gateway;this.origins=origins.split(",");}
 @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){var handler=gateway.getObject();registry.addHandler(handler,"/ws/tracking").setAllowedOrigins(origins).addInterceptors(new HandshakeInterceptor(){
  public boolean beforeHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler handler,Map<String,Object> attributes){try{var params=UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams();attributes.putAll(gateway.getObject().consume(params.getFirst("ticket")));return true;}catch(ApiException e){res.setStatusCode(HttpStatus.valueOf(e.status));return false;}}
  public void afterHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler handler,Exception exception){}
 });}
 @Bean RedisMessageListenerContainer locationEvents(RedisConnectionFactory factory){var container=new RedisMessageListenerContainer();container.setConnectionFactory(factory);container.addMessageListener((message,pattern)->{var data=Json.read(new String(message.getBody(),StandardCharsets.UTF_8));gateway.getObject().locationChanged(Json.text(data,"rider_id"));},new ChannelTopic("tracking.locations"));return container;}
 @Bean TopicExchange events(){return Broker.exchange();}
 @Bean Queue trackingQueue(){return new Queue("tracking.order.changed."+java.util.UUID.randomUUID(),false,true,true);}
 @Bean Binding trackingBinding(Queue trackingQueue){return Broker.bind(trackingQueue,"order.changed");}
 @Bean SimpleMessageListenerContainer orderEvents(ConnectionFactory factory,Queue trackingQueue){var container=new SimpleMessageListenerContainer(factory);container.setQueues(trackingQueue);container.setMessageListener(message->{var event=Json.read(new String(message.getBody(),StandardCharsets.UTF_8));var data=Json.object(event.get("data"));gateway.getObject().statusChanged(Json.text(data,"order_id"));});return container;}
}
