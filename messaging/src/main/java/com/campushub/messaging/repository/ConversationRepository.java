package com.campushub.messaging.repository;

import com.campushub.messaging.domain.Conversation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    Optional<Conversation> findByListingIdAndBuyerAccountId(UUID listingId, UUID buyerAccountId);

    @Query(
            value = """
                    select c from Conversation c
                    where c.buyerAccountId = :accountId or c.sellerAccountId = :accountId
                    order by coalesce(c.lastMessageAt, c.createdAt) desc, c.id desc
                    """,
            countQuery = """
                    select count(c) from Conversation c
                    where c.buyerAccountId = :accountId or c.sellerAccountId = :accountId
                    """
    )
    Page<Conversation> findForParticipant(@Param("accountId") UUID accountId, Pageable pageable);

    /*
     * 坑：如果用实体 setter 更新 lastMessageAt，Conversation 的 @Version 会让
     * 买卖双方同时发消息时一方抛 OptimisticLockException。
     * 这里用 JPQL 批量更新绕开 @Version（会话摘要只是展示字段，允许“后写赢”），
     * 并只在时间更新时前进，避免乱序提交把摘要回退成旧消息。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            update Conversation c
            set c.lastMessageAt = :sentAt, c.lastMessagePreview = :preview
            where c.id = :conversationId
              and (c.lastMessageAt is null or c.lastMessageAt < :sentAt)
            """)
    int recordLastMessage(
            @Param("conversationId") UUID conversationId,
            @Param("sentAt") Instant sentAt,
            @Param("preview") String preview);
}
