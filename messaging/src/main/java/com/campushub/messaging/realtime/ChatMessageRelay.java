package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * AFTER_COMMIT: never push a message the database might still roll back
 * ("ghost message" the recipient sees but history doesn't have).
 */
@Component
public class ChatMessageRelay {

    private final ChatEventBroadcaster broadcaster;

    public ChatMessageRelay(ChatEventBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageCreated(ChatMessageCreated event) {
        broadcaster.broadcast(event);
    }
}
