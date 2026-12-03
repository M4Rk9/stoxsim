package com.stoxsim.market.provider.upstox;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class UpstoxOptionAnalyticsTest {
  @Test
  void providerMissingValuesRemainUnavailableAndZeroGreeksAreRetained() {
    var rows =
        new ObjectMapper()
            .readTree(
                """
[{"underlying_key":"NSE_INDEX|Nifty 50","expiry":"2026-12-08","underlying_spot_price":25000,
  "call_options":{"instrument_key":"NSE_FO|123","market_data":{"oi":0},"option_greeks":{"delta":0,"theta":-2}},
  "put_options":{"instrument_key":"NSE_FO|124","market_data":{},"option_greeks":{}}}]
""");
    var result =
        UpstoxOptionAnalytics.parse(
            rows, "NSE_INDEX|Nifty 50", LocalDate.of(2026, 12, 8), Instant.EPOCH);
    assertThat(result.spot()).isEqualByComparingTo("25000");
    assertThat(result.contracts().get("NSE_FO|123").delta()).isZero();
    assertThat(result.contracts().get("NSE_FO|124").openInterest()).isNull();
    assertThat(
            UpstoxOptionAnalytics.parse(
                    rows, "NSE_INDEX|Nifty Bank", LocalDate.of(2026, 12, 8), Instant.EPOCH)
                .contracts())
        .isEmpty();
  }
}
