package com.stoxsim.market.provider.upstox;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class UpstoxOptionAnalytics {
  public record Metrics(
      BigDecimal openInterest,
      BigDecimal delta,
      BigDecimal gamma,
      BigDecimal theta,
      BigDecimal vega,
      BigDecimal iv) {}

  public record Snapshot(BigDecimal spot, Instant retrievedAt, Map<String, Metrics> contracts) {}

  private record Cached(Instant until, Snapshot snapshot) {}

  private final Map<String, Cached> cache = new HashMap<>();
  private final UpstoxClientFactory clients;
  private final ObjectMapper json;
  private final Clock clock;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

  public UpstoxOptionAnalytics(UpstoxClientFactory clients, ObjectMapper json, Clock clock) {
    this.clients = clients;
    this.json = json;
    this.clock = clock;
  }

  public synchronized Snapshot get(String underlying, LocalDate expiry) {
    String key = underlying + ":" + expiry;
    var previous = cache.get(key);
    if (previous != null && previous.until().isAfter(clock.instant())) return previous.snapshot();
    try {
      var uri =
          URI.create(
              "https://api.upstox.com/v2/option/chain?instrument_key="
                  + URLEncoder.encode(underlying, StandardCharsets.UTF_8)
                  + "&expiry_date="
                  + expiry);
      var request =
          HttpRequest.newBuilder(uri)
              .timeout(Duration.ofSeconds(6))
              .header("Authorization", clients.authorizationHeaders().get("Authorization"))
              .header("Accept", "application/json")
              .GET()
              .build();
      var response = http.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200 || response.body().length() > 2000000)
        throw new MarketDataUnavailableException("Option analytics unavailable");
      var snapshot =
          parse(json.readTree(response.body()).path("data"), underlying, expiry, clock.instant());
      cache.entrySet().removeIf(e -> e.getValue().until().isBefore(clock.instant()));
      if (cache.size() >= 80) cache.clear();
      cache.put(key, new Cached(clock.instant().plusSeconds(10), snapshot));
      return snapshot;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MarketDataUnavailableException("Option analytics interrupted", e);
    } catch (java.io.IOException e) {
      throw new MarketDataUnavailableException("Option analytics unavailable", e);
    }
  }

  static Snapshot parse(JsonNode rows, String underlying, LocalDate expiry, Instant at) {
    BigDecimal spot = null;
    Map<String, Metrics> metrics = new HashMap<>();
    for (var row : rows) {
      if (!underlying.equals(row.path("underlying_key").asText())
          || !expiry.toString().equals(row.path("expiry").asText())) continue;
      var observed = number(row, "underlying_spot_price");
      if (observed != null && observed.signum() > 0) spot = observed;
      for (String side : List.of("call_options", "put_options")) {
        var option = row.path(side);
        String key = option.path("instrument_key").asText();
        if (!key.matches("NSE_FO\\|[0-9]{1,16}")) continue;
        var greeks = option.path("option_greeks");
        metrics.put(
            key,
            new Metrics(
                number(option.path("market_data"), "oi"),
                number(greeks, "delta"),
                number(greeks, "gamma"),
                number(greeks, "theta"),
                number(greeks, "vega"),
                number(greeks, "iv")));
      }
    }
    return new Snapshot(spot, at, Map.copyOf(metrics));
  }

  private static BigDecimal number(JsonNode node, String field) {
    return node.path(field).isNumber() ? node.path(field).decimalValue() : null;
  }
}
