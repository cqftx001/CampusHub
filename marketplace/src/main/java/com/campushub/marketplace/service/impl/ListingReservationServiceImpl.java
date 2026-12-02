package com.campushub.marketplace.service.impl;

import com.campushub.marketplace.api.ListingDirectory;
import com.campushub.marketplace.api.ListingReservations;
import com.campushub.marketplace.api.ListingSnapshot;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.error.MarketplaceErrorCode;
import com.campushub.marketplace.error.MarketplaceException;
import com.campushub.marketplace.event.ListingChanged;
import com.campushub.marketplace.repository.ListingRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class ListingReservationServiceImpl implements ListingReservations, ListingDirectory {

    private final ListingRepository listingRepository;
    private final ApplicationEventPublisher events;

    public ListingReservationServiceImpl(
            ListingRepository listingRepository,
            ApplicationEventPublisher events
    ) {
        this.listingRepository = listingRepository;
        this.events = events;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ListingSnapshot> findListing(UUID listingId) {
        Objects.requireNonNull(listingId, "Listing ID cannot be null");

        return listingRepository.findById(listingId).map(ListingReservationServiceImpl::toSnapshot);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ListingSnapshot lockForUpdate(UUID listingId) {
        Objects.requireNonNull(listingId, "Listing ID cannot be null");

        return toSnapshot(findLocked(listingId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ListingSnapshot reserve(UUID listingId, UUID buyerAccountId) {
        Listing listing = findLocked(listingId);
        listing.reserveForOrder(buyerAccountId);
        listingRepository.flush();
        events.publishEvent(new ListingChanged(listingId));

        return toSnapshot(listing);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseReservation(UUID listingId) {
        Listing listing = findLocked(listingId);
        listing.releaseReservation();
        listingRepository.flush();
        events.publishEvent(new ListingChanged(listingId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void markSold(UUID listingId) {
        Listing listing = findLocked(listingId);
        listing.completeSale();
        listingRepository.flush();
        events.publishEvent(new ListingChanged(listingId));
    }

    /*
     * PostgreSQL 上 Hibernate 生成 SELECT ... FOR NO KEY UPDATE：
     * 与其它写锁互斥，但不阻塞 orders/conversations 插入时外键检查要的 FOR KEY SHARE。
     * 同一事务内第二次调用会再发一次加锁 SQL，但行锁已被本事务持有，属于重入，不会等待。
     */
    private Listing findLocked(UUID listingId) {
        return listingRepository.findByIdForUpdate(listingId)
                .orElseThrow(() -> new MarketplaceException(MarketplaceErrorCode.LISTING_NOT_FOUND));
    }

    private static ListingSnapshot toSnapshot(Listing listing) {
        return new ListingSnapshot(
                listing.getId(),
                listing.getSellerAccountId(),
                listing.getTitle(),
                listing.getPrice(),
                listing.getCurrency(),
                listing.getStatus()
        );
    }
}
