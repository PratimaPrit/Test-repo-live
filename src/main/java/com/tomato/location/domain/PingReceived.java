package com.tomato.location.domain;

import com.tomato.common.id.RiderId;
import java.time.Instant;

public record PingReceived(RiderId rider_id, Instant received_at, boolean online) {}
