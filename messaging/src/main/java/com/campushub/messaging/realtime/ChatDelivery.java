package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Last hop: push to the WebSocket sessions held by THIS instance.
 *
 * <p>The in-memory simple broker only knows local sessions. If the recipient
 * is connected to another instance, this is a silent no-op here and that
 * instance delivers it instead — that is why every instance receives every
 * event from Redis.</p>
 */
@Component
public class ChatDelivery {

    public static final String USER_QUEUE = "/queue/messages";

    private final SimpMessagingTemplate messagingTemplate;

    public ChatDelivery(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void deliverLocally(ChatMessageCreated event) {
        for (UUID recipient : event.recipientAccountIds()) {
            // 发送者也会收到一份：用于多端（手机+电脑）同步；客户端按 message.id 去重
            messagingTemplate.convertAndSendToUser(recipient.toString(), USER_QUEUE, event.message());
        }
    }
}
