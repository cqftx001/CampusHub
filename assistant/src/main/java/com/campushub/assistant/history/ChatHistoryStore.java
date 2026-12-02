package com.campushub.assistant.history;

import com.campushub.assistant.config.AssistantProperties;
import com.campushub.assistant.vo.HistoryMessage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Short-term chat memory: one Redis LIST per user, newest at the tail.
 *
 * <ul>
 *   <li>RPUSH appends the new user + assistant messages</li>
 *   <li>LTRIM keeps only the last N, so the prompt never grows without limit</li>
 *   <li>EXPIRE drops idle conversations</li>
 * </ul>
 *
 * Only plain text is stored (no tool calls / tool results). That keeps the prompt small,
 * and the model can always call a tool again to get fresh data.
 */
@Component
public class ChatHistoryStore {

    private static final String KEY_PREFIX = "campushub:assistant:history:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AssistantProperties properties;

    public ChatHistoryStore(StringRedisTemplate redis, ObjectMapper objectMapper, AssistantProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public List<HistoryMessage> load(UUID accountId) {
        List<String> rows = redis.opsForList().range(key(accountId), 0, -1);
        List<HistoryMessage> messages = new ArrayList<>();
        if (rows == null) {
            return messages;
        }
        for (String row : rows) {
            try {
                messages.add(objectMapper.readValue(row, HistoryMessage.class));
            } catch (JsonProcessingException ignored) {
                // A broken row should not break the whole chat; skip it.
            }
        }
        return messages;
    }

    public void append(UUID accountId, HistoryMessage... messages) {
        String key = key(accountId);
        for (HistoryMessage message : messages) {
            redis.opsForList().rightPush(key, toJson(message));
        }
        redis.opsForList().trim(key, -properties.historySize(), -1);
        redis.expire(key, properties.historyTtl());
    }

    public void clear(UUID accountId) {
        redis.delete(key(accountId));
    }

    private String key(UUID accountId) {
        return KEY_PREFIX + accountId;
    }

    private String toJson(HistoryMessage message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize chat history", e);
        }
    }
}
