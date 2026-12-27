package com.tomato.support.domain;

import com.tomato.common.id.*;

public record TicketOpened(TicketId id, OrderId order_id, TicketStatus status, String message) {}
