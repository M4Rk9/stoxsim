package com.stoxsim.market.api;

import java.time.Instant;
import java.util.List;

import com.stoxsim.market.data.MarketDataStatus;

public record MarketMoversResponse(
    String universe,
    Instant generatedAt,
    MarketDataStatus dataStatus,
    List<MarketMoverResponse> gainers,
    List<MarketMoverResponse> losers,
    Breadth breadth
) {
    public MarketMoversResponse(String universe, Instant generatedAt, MarketDataStatus dataStatus,
        List<MarketMoverResponse> gainers, List<MarketMoverResponse> losers) {
        this(universe, generatedAt, dataStatus, gainers, losers, null);
    }
    public record Breadth(int advancing, int declining, int unchanged, int covered, int expected, Instant oldestQuote, Instant newestQuote) {
        public static Breadth from(List<MarketMoverResponse> candidates, int expected) {
            Instant now = Instant.now();
            var usable = candidates.stream().filter(m -> m.changePercent() != null && m.priceTimestamp() != null
                && !m.priceTimestamp().isAfter(now) && (m.dataStatus() == MarketDataStatus.LIVE || m.dataStatus() == MarketDataStatus.CLOSED))
                .collect(java.util.stream.Collectors.toMap(MarketMoverResponse::instrumentKey, m -> m, (a,b) -> a)).values();
            int up = (int) usable.stream().filter(m -> m.changePercent().signum() > 0).count();
            int down = (int) usable.stream().filter(m -> m.changePercent().signum() < 0).count();
            return new Breadth(up, down, usable.size()-up-down, usable.size(), expected,
                usable.stream().map(MarketMoverResponse::priceTimestamp).min(Instant::compareTo).orElse(null),
                usable.stream().map(MarketMoverResponse::priceTimestamp).max(Instant::compareTo).orElse(null));
        }
    }
    public static MarketMoversResponse unavailable() {
        return unavailable("NIFTY_100");
    }

    public static MarketMoversResponse unavailable(String universe) {
        return new MarketMoversResponse(
            universe,
            null,
            MarketDataStatus.UNAVAILABLE,
            List.of(),
            List.of()
        );
    }
}
