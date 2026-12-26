package com.tomato.payment;
import com.tomato.common.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CheckoutTest {
 @Test void succeededOrderCannotStartAnotherCheckout(){
  var client=mock(InternalClient.class);var provider=mock(Cashfree.class);String id=UUID.randomUUID().toString();
  when(client.get("fulfillment","/internal/orders/"+id)).thenReturn(Json.map("id",id,"customer_id","c","status","PLACED","payment_status","SUCCEEDED","evaluation",false));
  var service=new PaymentService(mock(JdbcTemplate.class),mock(PlatformTransactionManager.class),client,provider,"http://localhost");
  assertEquals("CHECKOUT_UNAVAILABLE",assertThrows(ApiException.class,()->service.checkout(id,new Actor("c","customer",false,null))).code);
  verifyNoInteractions(provider);
 }
}
