package com.campushub.assistant.vo;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A write the assistant wants to do but is NOT allowed to do by itself.
 *
 * <p>The frontend shows it as a confirm card. Only when the user clicks "Confirm"
 * does the browser call the normal REST API ({@code POST /api/orders} or
 * {@code POST /api/conversations/.../messages}), so every existing check
 * (auth, ownership, row lock) still runs exactly as if the user clicked the normal button.</p>
 *
 * @param type   PLACE_ORDER or SEND_MESSAGE
 * @param text   pickup note for an order, message body for a message
 */
public record PendingAction(
        PendingActionType type,
        UUID listingId,
        String listingTitle,
        BigDecimal price,
        String currency,
        String text
) {
}
