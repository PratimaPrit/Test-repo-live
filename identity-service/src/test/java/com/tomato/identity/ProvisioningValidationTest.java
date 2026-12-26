package com.tomato.identity;
import com.tomato.common.*;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
class ProvisioningValidationTest {
 @Test void restaurantCoordinatesAreValidatedBeforeCreatingIdentity(){
  assertThrows(ApiException.class,()->IdentityController.validateProvisioning(Map.of("lat",89,"lng",10),"restaurant"));
  assertThrows(ApiException.class,()->IdentityController.validateProvisioning(Map.of(),"restaurant"));
  assertDoesNotThrow(()->IdentityController.validateProvisioning(Map.of("lat",12.9,"lng",77.5),"restaurant"));
 }
 @Test void riderCapacityMustBeAnIntegerInRange(){assertThrows(ApiException.class,()->IdentityController.validateProvisioning(Map.of("capacity",0),"rider"));}
}
