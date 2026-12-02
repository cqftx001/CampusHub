package com.campushub.order.repository;

import com.campushub.order.domain.OrderStatus;
import com.campushub.order.domain.PurchaseOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    Optional<PurchaseOrder> findByActiveListingId(UUID listingId);

    Page<PurchaseOrder> findByBuyerAccountId(UUID buyerAccountId, Pageable pageable);

    Page<PurchaseOrder> findBySellerAccountId(UUID sellerAccountId, Pageable pageable);

    long countByListingIdAndStatus(UUID listingId, OrderStatus status);
}
