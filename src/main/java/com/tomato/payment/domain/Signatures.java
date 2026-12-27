package com.tomato.payment.domain;

import com.tomato.common.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Signatures {
    private Signatures() {}

    static byte[] hmac(String secret, byte[] bytes) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(bytes);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC configuration failed", e);
        }
    }

    private static byte[] message(String prefix, byte[] body) {
        var a = prefix.getBytes(StandardCharsets.UTF_8);
        var result = Arrays.copyOf(a, a.length + body.length);
        System.arraycopy(body, 0, result, a.length, body.length);
        return result;
    }

    static void mock(String header, byte[] body, String secret, long now) {
        try {
            String[] p = header.split(",");
            if (p.length != 2 || !p[0].startsWith("t=") || !p[1].startsWith("v1="))
                throw new IllegalArgumentException();
            String t = p[0].substring(2);
            long ts = Long.parseLong(t);
            if (ts < now - 300 || ts > now + 300) throw new IllegalArgumentException();
            if (!MessageDigest.isEqual(
                    hmac(secret, message(t + ".", body)), HexFormat.of().parseHex(p[1].substring(3))))
                throw new IllegalArgumentException();
        } catch (Exception e) {
            throw new ApiException(401, "INVALID_SIGNATURE", "Invalid or expired webhook signature.");
        }
    }
}
