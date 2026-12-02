package com.campushub.messaging.vo;

import java.util.List;

/** Messages are always returned oldest → newest for direct rendering. */
public record ChatMessagePageView(List<ChatMessageView> items, boolean hasMore) {
}
