package com.campushub.marketplace.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ListingDetailCacheTest {

    @Test
    void cacheConnectionFailureFallsBackToTheLoaderOnce() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("test"));
        ListingDetailCache cache = new ListingDetailCache(redis, new ObjectMapper(), true);
        AtomicInteger loads = new AtomicInteger();

        assertThat(cache.get(UUID.randomUUID(), () -> {
            loads.incrementAndGet();
            return Optional.empty();
        })).isEmpty();
        assertThat(loads).hasValue(1);
    }
}
