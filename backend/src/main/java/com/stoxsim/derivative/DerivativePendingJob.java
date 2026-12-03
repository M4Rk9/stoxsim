package com.stoxsim.derivative;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DerivativePendingJob {
  private static final Logger LOG = LoggerFactory.getLogger(DerivativePendingJob.class);
  private final JdbcTemplate db;
  private final DerivativePendingOrders orders;
  private final DerivativeCatalog catalog;

  public DerivativePendingJob(
      JdbcTemplate db, DerivativePendingOrders orders, DerivativeCatalog catalog) {
    this.db = db;
    this.orders = orders;
    this.catalog = catalog;
  }

  @Scheduled(
      initialDelayString = "${stoxsim.trading.derivative-order-poll-ms:10000}",
      fixedDelayString = "${stoxsim.trading.derivative-order-poll-ms:10000}")
  public void execute() {
    if (!catalog.enabled()) return;
    var rows =
        db.queryForList(
            "SELECT id,user_id FROM derivative_pending_order WHERE status='PENDING' ORDER BY"
                + " updated_at,id LIMIT 50");
    for (var row : rows) {
      try {
        orders.process((UUID) row.get("user_id"), (UUID) row.get("id"));
      } catch (RuntimeException error) {
        LOG.warn("Pending derivative order will retry {}", row.get("id"));
      }
    }
  }
}
