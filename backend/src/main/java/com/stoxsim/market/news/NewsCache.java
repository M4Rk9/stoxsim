package com.stoxsim.market.news;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/** Bounded process-local cache. No expired articles or provider errors are served as fresh news. */
final class NewsCache {
    private record Entry(NewsResponse response, Instant expiresAt) {}
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private final ReentrantLock fetchLock = new ReentrantLock();
    private final Clock clock;
    private Instant window = Instant.EPOCH;
    private int requests;
    NewsCache(Clock clock) { this.clock = clock; }
    NewsResponse get(String key, String provider, Supplier<NewsResponse> fetch) {
        var hit = find(key);
        if (hit != null) return hit;
        // Coalesce concurrent misses without tying up a servlet thread behind upstream IO.
        if (!fetchLock.tryLock()) return unavailable(provider, "News is refreshing. Please retry shortly.");
        try {
            hit = find(key);
            if (hit != null) return hit;
            Instant now = clock.instant();
            if (!now.isBefore(window.plusSeconds(60))) { window = now; requests = 0; }
            if (requests >= 24) return unavailable(provider, "News request capacity is temporarily reached. Please retry in a minute.");
            requests++;
            NewsResponse result;
            try { result = fetch.get(); }
            catch (RuntimeException ignored) { result = unavailable(provider, "News could not be checked just now. Try again later or consult original sources."); }
            long ttl = result.status() == NewsResponse.Status.UNAVAILABLE ? 60 : 300;
            synchronized (entries) {
                entries.put(key, new Entry(result, clock.instant().plusSeconds(ttl)));
                while (entries.size() > 256) entries.remove(entries.keySet().iterator().next());
            }
            return result;
        } finally { fetchLock.unlock(); }
    }
    private NewsResponse find(String key) {
        synchronized (entries) {
            var entry = entries.get(key);
            if (entry == null) return null;
            if (!clock.instant().isBefore(entry.expiresAt())) { entries.remove(key); return null; }
            return entry.response();
        }
    }
    private NewsResponse unavailable(String provider, String message) {
        return new NewsResponse(NewsResponse.Status.UNAVAILABLE, provider, clock.instant(), List.of(), message);
    }
}
