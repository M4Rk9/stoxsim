package com.stoxsim.derivative;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DerivativeTriggerTest {
  private boolean trigger(String kind, boolean buy, String last, String price, String threshold) {
    return DerivativePendingOrders.triggered(
        kind, buy, new BigDecimal(last), new BigDecimal(price), new BigDecimal(threshold));
  }

  @Test
  void limitsUseExecutableSideAndStopsUseLastTrade() {
    assertThat(trigger("LIMIT", true, "99", "101", "100")).isFalse();
    assertThat(trigger("LIMIT", true, "99", "100", "100")).isTrue();
    assertThat(trigger("LIMIT", false, "101", "99", "100")).isFalse();
    assertThat(trigger("LIMIT", false, "101", "100", "100")).isTrue();
    assertThat(trigger("STOP", true, "100", "102", "100")).isTrue();
    assertThat(trigger("STOP", true, "99", "102", "100")).isFalse();
    assertThat(trigger("STOP", false, "100", "98", "100")).isTrue();
    assertThat(trigger("STOP", false, "101", "98", "100")).isFalse();
    assertThat(trigger("TARGET", false, "101", "100", "100")).isTrue();
    assertThat(trigger("TARGET", true, "99", "100", "100")).isTrue();
  }

  @Test
  void dateRangeBoundsProtectReportQueries() {
    var start = java.time.LocalDate.of(2026, 1, 1);
    assertThatCode(() -> DerivativeReports.validate(start, start.plusYears(1)))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> DerivativeReports.validate(start, start.minusDays(1)))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> DerivativeReports.validate(start, start.plusYears(1).plusDays(1)))
        .isInstanceOf(RuntimeException.class);
  }
}
