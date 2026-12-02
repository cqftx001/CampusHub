package com.campushub.messaging.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record OpenConversationRequest(@NotNull(message = "Listing ID is required") UUID listingId) {
}
