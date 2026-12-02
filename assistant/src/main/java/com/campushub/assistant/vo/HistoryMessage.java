package com.campushub.assistant.vo;

/**
 * One line of the conversation as stored in Redis and shown in the UI.
 *
 * @param role "user" or "assistant"
 */
public record HistoryMessage(String role, String content) {

    public static final String USER = "user";
    public static final String ASSISTANT = "assistant";
}
