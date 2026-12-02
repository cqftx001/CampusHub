package com.campushub.app.support;

import com.campushub.marketplace.domain.DeliveryMethod;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.domain.ListingCondition;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Creates committed listings (tests that race real transactions cannot use a
 * test-managed rollback) and removes them, plus dependent rows, afterwards.
 */
public final class MarketplaceFixtures {

    private final ListingRepository listingRepository;
    private final CategoryRepository categoryRepository;
    private final JdbcTemplate jdbcTemplate;
    private final List<UUID> createdListings = new ArrayList<>();

    public MarketplaceFixtures(
            ListingRepository listingRepository,
            CategoryRepository categoryRepository,
            JdbcTemplate jdbcTemplate
    ) {
        this.listingRepository = listingRepository;
        this.categoryRepository = categoryRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    public Listing activeListing(UUID sellerAccountId, String price) {
        Listing listing = new Listing(
                sellerAccountId,
                categoryRepository.findBySlug("phones").orElseThrow(),
                null,
                "Fixture listing " + UUID.randomUUID(),
                "Listing created by integration tests",
                2024,
                ListingCondition.GOOD,
                new BigDecimal(price),
                "Los Angeles, CA",
                DeliveryMethod.LOCAL_PICKUP,
                List.of("https://images.example.com/" + UUID.randomUUID() + ".jpg")
        );

        Listing saved = listingRepository.saveAndFlush(listing);
        createdListings.add(saved.getId());
        return saved;
    }

    public void cleanUp() {
        for (UUID listingId : createdListings) {
            jdbcTemplate.update("""
                    DELETE FROM messaging.messages WHERE conversation_id IN
                        (SELECT id FROM messaging.conversations WHERE listing_id = ?)
                    """, listingId);
            jdbcTemplate.update("DELETE FROM messaging.conversations WHERE listing_id = ?", listingId);
            jdbcTemplate.update("DELETE FROM ordering.orders WHERE listing_id = ?", listingId);
            listingRepository.deleteById(listingId);
        }
        createdListings.clear();
    }
}
