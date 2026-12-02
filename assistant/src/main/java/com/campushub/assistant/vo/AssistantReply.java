package com.campushub.assistant.vo;

import java.util.List;

/**
 * @param reply   the assistant's text answer
 * @param actions writes waiting for the user's confirmation (usually empty)
 */
public record AssistantReply(String reply, List<PendingAction> actions) {

    public AssistantReply {
        actions = List.copyOf(actions);
    }
}
