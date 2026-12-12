package com.stoxsim.market.news;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.ReentrantLock;

/** Bounded, process-local admission and optional headline cache. Never stores account data. */
final class NewsRequestGuard {
    private static final int MAX_ENTRIES = 512;
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final Map<String, Entry> cache = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, Window> windows = new LinkedHashMap<>();
    private final ReentrantLock[] stripes = new ReentrantLock[64];
    private final Semaphore concurrent = new Semaphore(4);

    NewsRequestGuard() {
        for (int i = 0; i < stripes.length; i++) stripes[i] = new ReentrantLock();
    }

    private record Entry(NewsResponse response, Instant expiresAt) {}
    private record Window(Instant start, int count) {}

    synchronized Optional<NewsResponse> find(String key, Instant now) {
        var entry = cache.get(key);
        if (entry == null) return Optional.empty();
        if (!now.isBefore(entry.expiresAt())) {
            cache.remove(key);
            return Optional.empty();
        }
        // Never serve a headline outside the seven-day display window.
        if (entry.response().articles().stream()
                .anyMatch(a -> a.publishedAt().isBefore(now.minus(Duration.ofDays(7))))) {
            cache.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.response());
    }

    synchronized void store(String key, NewsResponse response, Instant now) {
        Duration ttl = switch (response.status()) {
            case AVAILABLE -> Duration.ofMinutes(2);
            case EMPTY -> Duration.ofSeconds(30);
            case UNAVAILABLE, DISABLED -> Duration.ZERO;
        };
        if (ttl.isZero()) return;
        cache.put(key, new Entry(response, now.plus(ttl)));
        while (cache.size() > MAX_ENTRIES) cache.remove(cache.keySet().iterator().next());
    }

    synchronized void clear() { cache.clear(); }

    ReentrantLock stripe(String key) {
        return stripes[Math.floorMod(key.hashCode(), stripes.length)];
    }

    boolean tryAcquire(String provider, Instant now, int limit) {
        if (!concurrent.tryAcquire()) return false;
        synchronized (this) {
            var window = windows.get(provider);
            if (window == null || !now.isBefore(window.start().plus(WINDOW))) {
                window = new Window(now, 0);
            }
            if (window.count() >= limit) {
                concurrent.release();
                return false;
            }
            windows.put(provider, new Window(window.start(), window.count() + 1));
            return true;
        }
    }

    void release() { concurrent.release(); }
}
