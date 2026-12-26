package com.tomato.payment;
import com.tomato.common.ApiException;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;
class SignaturesTest {
 @Test void evaluatorSignatureIsRawBodyBoundAndFresh(){String secret="whsec_aiopen_r2_test",body="{\"id\":\"x\",\"type\":\"payment.succeeded\"}",t="1798000000";String sig=HexFormat.of().formatHex(Signatures.hmac(secret,(t+"."+body).getBytes(StandardCharsets.UTF_8)));Signatures.evaluation("t="+t+",v1="+sig,body.getBytes(StandardCharsets.UTF_8),secret,Long.parseLong(t));assertThrows(ApiException.class,()->Signatures.evaluation("t="+t+",v1="+sig,(body+" ").getBytes(StandardCharsets.UTF_8),secret,Long.parseLong(t)));assertThrows(ApiException.class,()->Signatures.evaluation("t="+t+",v1="+sig,body.getBytes(StandardCharsets.UTF_8),secret,Long.parseLong(t)+301));}
 @Test void cashfreeSignatureUsesTimestampFollowedByRawBodyAndAllowsProviderRetry(){String secret="webhook-test-key",timestamp="1798000000000",body="{\"type\":\"payment\"}";String sig=java.util.Base64.getEncoder().encodeToString(Signatures.hmac(secret,(timestamp+body).getBytes(StandardCharsets.UTF_8)));assertDoesNotThrow(()->Signatures.cashfree(timestamp,sig,body.getBytes(StandardCharsets.UTF_8),secret,Long.parseLong(timestamp)+3600000));}
}
