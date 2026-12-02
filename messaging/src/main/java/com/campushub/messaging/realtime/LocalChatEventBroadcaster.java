package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;

/** Single-instance mode: no Redis hop, deliver in process. */
public class LocalChatEventBroadcaster implements ChatEventBroadcaster {

    private final ChatDelivery delivery;

    public LocalChatEventBroadcaster(ChatDelivery delivery) {
        this.delivery = delivery;
    }

    @Override
    public void broadcast(ChatMessageCreated event) {
        delivery.deliverLocally(event);
    }
}
