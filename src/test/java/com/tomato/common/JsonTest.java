package com.tomato.common;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.common.id.*;
import com.tomato.common.security.Role;
import com.tomato.fulfillment.domain.MenuItemChange;
import com.tomato.location.Ping;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class JsonTest {
    record Inner(BigDecimal amount) {}

    record Body(OrderId order_id, String text, Integer count, Boolean flag, Role role, Instant at, List<Inner> inner) {}

    static ApiException refusal(String body) {
        var refused = assertThrows(ApiException.class, () -> Json.read(body, Body.class), body);
        assertEquals(400, refused.status, body);
        return refused;
    }

    static void refuses(String field, String code, String body) {
        var refused = refusal(body);
        assertEquals(field, refused.field, body);
        assertEquals(code, refused.code, body);
    }

    @Test
    void wrongTypesNameTheFieldAtFault() {
        refuses("text", "INVALID_INPUT", "{\"text\":5}");
        refuses("text", "INVALID_INPUT", "{\"text\":true}");
        refuses("text", "INVALID_INPUT", "{\"text\":{}}");
        refuses("count", "INVALID_INPUT", "{\"count\":1.5}");
        refuses("count", "INVALID_INPUT", "{\"count\":\"x\"}");
        refuses("flag", "INVALID_INPUT", "{\"flag\":\"yes\"}");
        refuses("flag", "INVALID_INPUT", "{\"flag\":1}");
        refuses("at", "INVALID_TIMESTAMP", "{\"at\":\"yesterday\"}");
        refuses("amount", "INVALID_AMOUNT", "{\"inner\":[{\"amount\":\"x\"}]}");
        refuses("inner", "INVALID_INPUT", "{\"inner\":[5]}");
        refuses("order_id", "INVALID_ID", "{\"order_id\":\"nope\"}");
        refuses("role", "INVALID_INPUT", "{\"role\":1}");
        refuses("role", "INVALID_INPUT", "{\"role\":\"1\"}");
        assertEquals(
                "role must be one of [customer, restaurant, rider, admin].",
                refusal("{\"role\":\"chef\"}").getMessage());
    }

    @Test
    void charactersPostgresCannotStoreAreRefused() {
        assertEquals(
                "text contains a character that is not allowed.",
                refusal("{\"text\":\"a\\u0000b\"}").getMessage());
    }

    @Test
    void whatIsNotAnObjectNamesNoField() {
        for (String body : List.of("null", "[]", "5", "", "{\"text\":")) assertNull(refusal(body).field, body);
    }

    @Test
    void optionalFieldsMayBeLeftOutOrNull() {
        assertEquals(new Body(null, null, null, null, null, null, null), Json.read("{}", Body.class));
        assertEquals(Ping.at(12.9, 77.5), Json.read("{\"lat\":12.9,\"lng\":77.5}", Ping.class));
        assertEquals(new MenuItemChange(null, null, false), Json.read("{\"available\":false}", MenuItemChange.class));
        assertEquals(Ping.at(12.9, 77.5), Json.read("{\"lat\":12.9,\"lng\":77.5,\"session_id\":null}", Ping.class));
    }

    @Test
    void unknownFieldsAreIgnored() {
        assertEquals(
                "x",
                Json.read("{\"text\":\"x\",\"colour\":\"red\"}", Body.class).text());
    }

    @Test
    void idsShowWhatTheyBelongTo() {
        var uuid = UUID.fromString("01890a5d-ac96-774b-bcce-b302099a8057");
        assertEquals("\"order_01h455vb4pex5vsknk084sn02q\"", Json.write(OrderId.of(uuid)));
        assertEquals("\"rider_01h455vb4pex5vsknk084sn02q\"", Json.write(new AccountId(Role.RIDER, uuid)));
        assertEquals(uuid, OrderId.valueOf("order_01h455vb4pex5vsknk084sn02q").uuid());
        for (String wrong : List.of("rider_01h455vb4pex5vsknk084sn02q", uuid.toString(), "order_", ""))
            assertThrows(IllegalArgumentException.class, () -> OrderId.valueOf(wrong), wrong);
        assertNull(RiderId.of(null));
    }
}
