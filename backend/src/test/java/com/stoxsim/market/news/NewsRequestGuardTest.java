package com.stoxsim.market.news;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class NewsRequestGuardTest {
    private final Instant now = Instant.parse("2026-11-15T12:00:00Z");
    private NewsResponse available(Instant published) {
        return new NewsResponse(NewsResponse.Status.AVAILABLE, "Upstox", now,
            List.of(new NewsResponse.Article("Headline", "example.com", "https://example.com/story", published)), "sample");
    }

    @Test void expiresAndPreservesOriginalCheckTime() {
        var guard = new NewsRequestGuard();
        var response = available(now.minusSeconds(30));
        guard.store("listing", response, now);
        assertThat(guard.find("listing", now.plusSeconds(119))).contains(response);
        assertThat(guard.find("listing", now.plusSeconds(120))).isEmpty();
    }

    @Test void cacheBoundAndSevenDayBoundary() {
        var guard = new NewsRequestGuard();
        guard.store("old", available(now.minusSeconds(604799)), now);
        assertThat(guard.find("old", now.plusSeconds(2))).isEmpty();
        for (int i = 0; i < 513; i++) guard.store("listing-" + i, available(now), now);
        assertThat(guard.find("listing-0", now)).isEmpty();
        assertThat(guard.find("listing-512", now)).isPresent();
    }

    @Test void emptyExpiresSoonerAndFailuresAreNotCached() {
        var guard = new NewsRequestGuard();
        for (var status : List.of(NewsResponse.Status.EMPTY, NewsResponse.Status.UNAVAILABLE, NewsResponse.Status.DISABLED)) {
            guard.store(status.name(), new NewsResponse(status, "Upstox", now, List.of(), ""), now);
        }
        assertThat(guard.find("EMPTY", now.plusSeconds(29))).isPresent();
        assertThat(guard.find("EMPTY", now.plusSeconds(30))).isEmpty();
        assertThat(guard.find("UNAVAILABLE", now)).isEmpty();
        assertThat(guard.find("DISABLED", now)).isEmpty();
    }

    @Test void limitsProviderRequestsAndConcurrentWork() {
        var guard = new NewsRequestGuard();
        assertThat(guard.tryAcquire("Upstox", now, 1)).isTrue();
        guard.release();
        assertThat(guard.tryAcquire("Upstox", now, 1)).isFalse();
        assertThat(guard.tryAcquire("Alpaca", now, 1)).isTrue();
        guard.release();
        assertThat(guard.tryAcquire("Upstox", now.plusSeconds(60), 1)).isTrue();
        guard.release();
        for (int i = 0; i < 4; i++) assertThat(guard.tryAcquire("Alpaca", now.plusSeconds(60), 20)).isTrue();
        assertThat(guard.tryAcquire("Alpaca", now.plusSeconds(60), 20)).isFalse();
        for (int i = 0; i < 4; i++) guard.release();
    }
}
