package com.campushub.messaging.vo;

import java.util.List;

public record ConversationPageView(
        List<ConversationView> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {
}
