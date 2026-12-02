package com.campushub.order.event;

import java.util.UUID;

/** Published inside the reserve transaction; handled after commit. */
public record OrderReservedEvent(UUID orderId) {
}
