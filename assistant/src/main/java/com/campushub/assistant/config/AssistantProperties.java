package com.campushub.assistant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param maxToolRounds   how many times the model may ask for tools in one user turn.
 *                        Stops a confused model from looping forever (and burning tokens).
 * @param historySize     how many past messages (user + assistant) are sent back to the model
 * @param historyTtl      chat history expires after this much inactivity
 */
@ConfigurationProperties(prefix = "campushub.assistant")
public record AssistantProperties(
        @DefaultValue("5") int maxToolRounds,
        @DefaultValue("20") int historySize,
        @DefaultValue("24h") Duration historyTtl
) {
}
