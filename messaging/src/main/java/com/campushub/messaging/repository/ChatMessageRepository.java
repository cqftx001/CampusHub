package com.campushub.messaging.repository;

import com.campushub.messaging.domain.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Keyset (cursor) pagination on (created_at, id) instead of OFFSET:
 * new messages arriving while a user scrolls do not shift pages, and the
 * query cost does not grow with how far back the user scrolls.
 */
public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {

    Optional<ChatMessage> findByConversationIdAndSenderAccountIdAndClientMessageId(
            UUID conversationId, UUID senderAccountId, String clientMessageId);

    /** Latest page, newest first. */
    @Query("""
            select m from ChatMessage m
            where m.conversationId = :conversationId
            order by m.createdAt desc, m.id desc
            """)
    List<ChatMessage> findLatest(@Param("conversationId") UUID conversationId, Pageable pageable);

    /** Older than the cursor, newest first (scrolling up). */
    @Query("""
            select m from ChatMessage m
            where m.conversationId = :conversationId
              and (m.createdAt < :createdAt or (m.createdAt = :createdAt and m.id < :id))
            order by m.createdAt desc, m.id desc
            """)
    List<ChatMessage> findBefore(
            @Param("conversationId") UUID conversationId,
            @Param("createdAt") Instant createdAt,
            @Param("id") UUID id,
            Pageable pageable);

    /** Newer than the cursor, oldest first (catch-up after reconnect). */
    @Query("""
            select m from ChatMessage m
            where m.conversationId = :conversationId
              and (m.createdAt > :createdAt or (m.createdAt = :createdAt and m.id > :id))
            order by m.createdAt asc, m.id asc
            """)
    List<ChatMessage> findAfter(
            @Param("conversationId") UUID conversationId,
            @Param("createdAt") Instant createdAt,
            @Param("id") UUID id,
            Pageable pageable);
}
