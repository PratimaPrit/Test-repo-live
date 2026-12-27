package com.tomato.tracking.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.common.id.OrderId;
import com.tomato.fulfillment.*;
import java.time.Instant;
import java.util.UUID;

/** The JSON that goes over the tracking WebSocket. */
final class TrackingMessages {
    private TrackingMessages() {}

    /** What a client may send. */
    record FromClient(String type, OrderId order_id) {}

    enum Type {
        @JsonProperty("snapshot")
        SNAPSHOT,
        @JsonProperty("status")
        STATUS,
        @JsonProperty("rider_location")
        RIDER_LOCATION,
        @JsonProperty("eta")
        ETA,
        @JsonProperty("heartbeat")
        HEARTBEAT,
        @JsonProperty("error")
        ERROR
    }

    record Event<T>(UUID event_id, Type type, OrderId order_id, Instant occurred_at, long order_version, T data) {}

    record Eta(Long eta_seconds, EtaMethod eta_method, Instant as_of) {}

    record Heartbeat(Instant server_time) {}

    record Failure(String code, boolean retryable) {}
}
