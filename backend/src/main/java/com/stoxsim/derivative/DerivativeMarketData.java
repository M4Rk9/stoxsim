package com.stoxsim.derivative;

import com.stoxsim.market.data.Candle;
import com.stoxsim.market.provider.upstox.UpstoxHistoricalCandleClient;
import com.stoxsim.order.service.TradingValidationException;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DerivativeMarketData {
  private final DerivativeCatalog catalog;
  private final UpstoxHistoricalCandleClient candles;
  private final Clock clock;

  public record Series(List<Candle> candles, String interval, String provider) {}

  public DerivativeMarketData(
      DerivativeCatalog catalog, UpstoxHistoricalCandleClient candles, Clock clock) {
    this.catalog = catalog;
    this.candles = candles;
    this.clock = clock;
  }

  public Series history(UUID contractId, boolean underlying, String interval) {
    var c =
        catalog
            .activeSnapshot(contractId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    if (!List.of("1m", "5m", "15m", "1h", "1d").contains(interval))
      throw new TradingValidationException("Unsupported chart interval.");
    var to = LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata")));
    if (c.expiry().isBefore(to))
      throw new TradingValidationException(
          "Expired contract history is unavailable from this feed.");
    String unit = interval.endsWith("m") ? "minutes" : interval.equals("1h") ? "hours" : "days";
    int count = Integer.parseInt(interval.substring(0, interval.length() - 1));
    var from = to.minusDays(interval.equals("1d") ? 365 : interval.equals("1h") ? 30 : 5);
    var rows =
        candles.getRange(underlying ? c.underlyingKey() : c.providerKey(), unit, count, from, to);
    var ordered = new TreeMap<Instant, Candle>();
    for (var bar : rows) {
      if (bar == null || bar.timestamp() == null || (bar.volume() != null && bar.volume() < 0)
          || bar.open() == null
          || bar.high() == null
          || bar.low() == null
          || bar.close() == null
          || bar.low().signum() < 0
          || bar.high().compareTo(bar.low()) < 0
          || bar.open().compareTo(bar.low()) < 0
          || bar.open().compareTo(bar.high()) > 0
          || bar.close().compareTo(bar.low()) < 0
          || bar.close().compareTo(bar.high()) > 0) continue;
      if (!bar.timestamp().isAfter(clock.instant())
          && !bar.timestamp().atZone(ZoneId.of("Asia/Kolkata")).toLocalDate().isBefore(from))
        ordered.put(bar.timestamp(), bar);
    }
    return new Series(List.copyOf(ordered.values()), interval, "Upstox");
  }
}
