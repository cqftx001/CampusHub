package com.campushub.order.repository;

import com.campushub.order.domain.OrderStatus;
import com.campushub.order.domain.PurchaseOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    Optional<PurchaseOrder> findByActiveListingId(UUID listingId);

    Page<PurchaseOrder> findByBuyerAccountId(UUID buyerAccountId, Pageable pageable);

    Page<PurchaseOrder> findBySellerAccountId(UUID sellerAccountId, Pageable pageable);

    long countByListingIdAndStatus(UUID listingId, OrderStatus status);

    /** 定时任务用：找出一批已过期但还在 RESERVED 的订单 id（最早过期的优先）。 */
    @Query("""
            select o.id from PurchaseOrder o
            where o.status = com.campushub.order.domain.OrderStatus.RESERVED
              and o.expiresAt < :now
            order by o.expiresAt
            """)
    List<UUID> findExpiredReservationIds(@Param("now") Instant now, Pageable pageable);
}
