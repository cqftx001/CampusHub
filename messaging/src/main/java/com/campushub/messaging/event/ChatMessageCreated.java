package com.campushub.messaging.event;

import com.campushub.messaging.vo.ChatMessageView;

import java.util.List;
import java.util.UUID;

/**
 * Published inside the sending transaction; relayed to WebSocket clients only
 * after commit. Also the payload carried over Redis Pub/Sub.
 */
public record ChatMessageCreated(ChatMessageView message, List<UUID> recipientAccountIds) {
}
