package org.misqzy.flectoneplaceholdercontrol.common.module;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class PlaceholderCacheTest {

    @Test
    void cachesWithinTtlExpiresAfterAndInvalidatesPerPlayer() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlaceholderCache cache = new PlaceholderCache(clock::get);

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();

        PlaceholderCache.CacheKey k1 = new PlaceholderCache.CacheKey("server", "server_tps", false, p1, null, "en");
        PlaceholderCache.CacheKey k2 = new PlaceholderCache.CacheKey("server", "server_tps", false, p2, null, "en");
        PlaceholderCache.CacheKey kNull = new PlaceholderCache.CacheKey("static", "missing", false, p1, null, "en");

        assertFalse(cache.get(k1).hit());

        cache.put(k1, "20.0", 500L);
        cache.put(k2, "19.9", 500L);
        cache.put(kNull, null, 500L);

        assertTrue(cache.get(k1).hit());
        assertEquals("20.0", cache.get(k1).value());
        assertTrue(cache.get(kNull).hit());
        assertNull(cache.get(kNull).value());

        // Per-player invalidation removes only p1's entries
        cache.invalidatePlayer(p1);
        assertFalse(cache.get(k1).hit());
        assertFalse(cache.get(kNull).hit());
        assertTrue(cache.get(k2).hit());

        // TTL expiry
        clock.addAndGet(500L);
        assertFalse(cache.get(k2).hit());
    }
}
