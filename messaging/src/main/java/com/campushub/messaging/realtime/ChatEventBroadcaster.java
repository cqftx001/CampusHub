package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;

/** Fans a committed chat message out to every application instance. */
public interface ChatEventBroadcaster {

    void broadcast(ChatMessageCreated event);
}
