package com.campushub.marketplace.cache;

import com.campushub.marketplace.event.ListingChanged;
import com.campushub.marketplace.vo.ListingView;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Component
public class ListingDetailCache {

    private static final Logger LOGGER = LoggerFactory.getLogger(ListingDetailCache.class);
    private static final String PREFIX = "marketplace:listing-detail:v1:";
    private static final String NOT_FOUND = "-";
    private static final String FILL_MARKER_PREFIX = "!";
    private static final Duration FILL_MARKER_TTL = Duration.ofSeconds(15);

    // A writer deletes the marker after commit, so an older read cannot repopulate the key.
    private static final DefaultRedisScript<Long> FILL_IF_CURRENT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                redis.call('PSETEX', KEYS[1], ARGV[2], ARGV[3])
                return 1
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public ListingDetailCache(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            @Value("${campushub.marketplace.listing-cache-enabled:true}") boolean enabled
    ) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
    }

    public Optional<ListingView> get(UUID listingId, Supplier<Optional<ListingView>> load) {
        if (!enabled) {
            return load.get();
        }

        String key = PREFIX + listingId;
        String marker = null;
        try {
            String cached = redis.opsForValue().get(key);
            if (NOT_FOUND.equals(cached)) {
                return Optional.empty();
            }
            if (cached == null) {
                String candidate = FILL_MARKER_PREFIX + UUID.randomUUID();
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, candidate, FILL_MARKER_TTL))) {
                    marker = candidate;
                }
            } else if (!cached.startsWith(FILL_MARKER_PREFIX)) {
                return Optional.of(objectMapper.readValue(cached, ListingView.class));
            }
        } catch (DataAccessException | JsonProcessingException exception) {
            LOGGER.debug("Could not read listing detail cache for {}", listingId, exception);
        }

        Optional<ListingView> listing = load.get();
        if (marker != null) {
            fill(key, marker, listing);
        }
        return listing;
    }

    private void fill(String key, String marker, Optional<ListingView> listing) {
        try {
            String value = listing.isPresent() ? objectMapper.writeValueAsString(listing.get()) : NOT_FOUND;
            long ttlMillis = listing.isPresent()
                    ? ThreadLocalRandom.current().nextLong(45_000, 60_001)
                    : 5_000;
            redis.execute(FILL_IF_CURRENT, List.of(key), marker, Long.toString(ttlMillis), value);
        } catch (DataAccessException | JsonProcessingException exception) {
            LOGGER.debug("Could not fill listing detail cache for {}", key, exception);
        }
    }

    @TransactionalEventListener
    public void invalidate(ListingChanged event) {
        if (enabled) {
            try {
                redis.delete(PREFIX + event.listingId());
            } catch (DataAccessException exception) {
                LOGGER.warn("Could not invalidate listing detail cache for {}", event.listingId(), exception);
            }
        }
    }
}
