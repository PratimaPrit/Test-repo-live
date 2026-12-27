package com.tomato.payment.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class SignaturesTest {
    @Test
    void evaluatorSignatureIsRawBodyBoundAndFresh() {
        String secret = "whsec_aiopen_r2_test",
                body = "{\"id\":\"x\",\"type\":\"payment.succeeded\"}",
                t = "1798000000";
        String sig =
                HexFormat.of().formatHex(Signatures.hmac(secret, (t + "." + body).getBytes(StandardCharsets.UTF_8)));
        Signatures.mock("t=" + t + ",v1=" + sig, body.getBytes(StandardCharsets.UTF_8), secret, Long.parseLong(t));
        assertThrows(
                ApiException.class,
                () -> Signatures.mock(
                        "t=" + t + ",v1=" + sig,
                        (body + " ").getBytes(StandardCharsets.UTF_8),
                        secret,
                        Long.parseLong(t)));
        assertThrows(
                ApiException.class,
                () -> Signatures.mock(
                        "t=" + t + ",v1=" + sig,
                        body.getBytes(StandardCharsets.UTF_8),
                        secret,
                        Long.parseLong(t) + 301));
    }
}
