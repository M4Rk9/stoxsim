package com.stoxsim.derivative;

import com.stoxsim.derivative.DerivativeBook.Action;
import com.stoxsim.order.service.TradingValidationException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DerivativePendingOrders {
  private final JdbcTemplate db;
  private final DerivativeCatalog catalog;
  private final DerivativeTradingService trading;

  public record Pending(
      UUID id,
      UUID contractId,
      String symbol,
      Action action,
      int lots,
      String kind,
      BigDecimal threshold,
      String status,
      int version,
      Instant createdAt,
      UUID fillId) {}

  public DerivativePendingOrders(
      JdbcTemplate db, DerivativeCatalog catalog, DerivativeTradingService trading) {
    this.db = db;
    this.catalog = catalog;
    this.trading = trading;
  }

  private void lock(UUID user) {
    db.update(
        "INSERT INTO derivative_wallet(user_id,cash) VALUES (?,?) ON CONFLICT DO NOTHING",
        user,
        DerivativeBook.STARTING_CASH);
    db.queryForObject(
        "SELECT cash FROM derivative_wallet WHERE user_id=? FOR UPDATE", BigDecimal.class, user);
  }

  private void validate(
      UUID user, UUID contract, Action action, int lots, String kind, BigDecimal threshold) {
    var c =
        catalog
            .activeSnapshot(contract)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    if (c.expiry().isBefore(trading.today())
        || action == null
        || action == Action.EXPIRY
        || lots < 1
        || lots > 100
        || kind == null
        || !List.of("LIMIT", "STOP", "TARGET").contains(kind)
        || threshold == null
        || threshold.signum() <= 0
        || threshold.scale() > 6
        || threshold.compareTo(BigDecimal.valueOf(1000000)) > 0
        || threshold.remainder(c.tickSize()).signum() != 0)
      throw new TradingValidationException("Check order type, lots and contract tick size.");
    if (kind.equals("TARGET") && action != Action.CLOSE)
      throw new TradingValidationException("Targets close an existing position.");
    if (action == Action.OPEN_SHORT && c.kind() != DerivativeCatalog.Kind.FUT)
      throw new TradingValidationException("Option selling is unavailable.");
    if (action == Action.CLOSE) {
      Integer held =
          db
              .query(
                  "SELECT lots FROM derivative_position WHERE user_id=? AND contract_id=?",
                  (r, i) -> r.getInt(1),
                  user,
                  contract)
              .stream()
              .findFirst()
              .orElse(0);
      if (lots > held)
        throw new TradingValidationException("Close lots exceed the current position.");
    }
  }

  @Transactional
  public Pending create(
      UUID user,
      UUID contract,
      UUID request,
      Action action,
      int lots,
      String kind,
      BigDecimal threshold) {
    lock(user);
    var existing =
        db.query(select() + " WHERE p.user_id=? AND p.request_key=?", this::row, user, request);
    if (!existing.isEmpty()) {
      Pending p = existing.getFirst();
      if (!p.contractId().equals(contract)
          || p.action() != action
          || p.lots() != lots
          || !p.kind().equals(kind)
          || threshold == null
          || p.threshold().compareTo(threshold) != 0)
        throw new ResponseStatusException(
            HttpStatus.CONFLICT, "Request key already used for another order.");
      return p;
    }
    validate(user, contract, action, lots, kind, threshold);
    if (db.queryForObject(
            "SELECT count(*) FROM derivative_pending_order WHERE user_id=? AND status='PENDING'",
            Integer.class,
            user)
        >= 50) throw new TradingValidationException("At most 50 pending orders are allowed.");
    UUID id = UUID.randomUUID();
    db.update(
        "INSERT INTO"
            + " derivative_pending_order(id,user_id,contract_id,request_key,action,lots,kind,threshold)"
            + " VALUES (?,?,?,?,?,?,?,?)",
        id,
        user,
        contract,
        request,
        action.name(),
        lots,
        kind,
        threshold);
    return get(user, id);
  }

  public List<Pending> list(UUID user) {
    return db.query(
        select()
            + " WHERE p.user_id=? ORDER BY (p.status='PENDING') DESC,p.created_at DESC,p.id LIMIT"
            + " 100",
        this::row,
        user);
  }

  @Transactional
  public Pending change(
      UUID user, UUID id, int version, int lots, BigDecimal threshold, boolean cancel) {
    lock(user);
    Pending p = get(user, id);
    if (!p.status().equals("PENDING") || p.version() != version)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Order changed. Refresh before editing.");
    if (!cancel) validate(user, p.contractId(), p.action(), lots, p.kind(), threshold);
    db.update(
        "UPDATE derivative_pending_order SET"
            + " lots=?,threshold=?,status=?,version=version+1,updated_at=now() WHERE id=?",
        cancel ? p.lots() : lots,
        cancel ? p.threshold() : threshold,
        cancel ? "CANCELLED" : "PENDING",
        id);
    return get(user, id);
  }

  @Transactional
  public void process(UUID user, UUID id) {
    if (!catalog.enabled()) return;
    lock(user);
    Pending p = get(user, id);
    if (!p.status().equals("PENDING")) return;
    var c = catalog.activeSnapshot(p.contractId());
    if (c.isEmpty() || c.get().expiry().isBefore(trading.today())) {
      finish(id, "EXPIRED", null);
      return;
    }
    // Move to the back of the work queue even when quotes or market sessions are unavailable.
    db.update("UPDATE derivative_pending_order SET updated_at=now() WHERE id=?", id);
    if (!trading.marketOpen()) return;
    try {
      var fill =
          trading.executeConditional(
              user, p.contractId(), p.id(), p.action(), p.lots(), p.kind(), p.threshold());
      if (fill != null) {
        finish(id, "FILLED", fill.id());
        // A stop and target for the same position must never both close it.
        if (p.action() == Action.CLOSE)
          db.update(
              "UPDATE derivative_pending_order SET"
                  + " status='CANCELLED',version=version+1,updated_at=now() WHERE user_id=? AND"
                  + " contract_id=? AND action='CLOSE' AND status='PENDING'",
              user,
              p.contractId());
      }
    } catch (TradingValidationException invalid) {
      finish(id, "REJECTED", null);
    } catch (ResponseStatusException unavailable) {
      if (unavailable.getStatusCode().value() != 503 && unavailable.getStatusCode().value() != 409)
        throw unavailable;
    }
  }

  private void finish(UUID id, String status, UUID fill) {
    db.update(
        "UPDATE derivative_pending_order SET status=?,fill_id=?,version=version+1,updated_at=now()"
            + " WHERE id=?",
        status,
        fill,
        id);
  }

  static boolean triggered(
      String kind, boolean buy, BigDecimal last, BigDecimal executable, BigDecimal threshold) {
    int comparison = (kind.equals("STOP") ? last : executable).compareTo(threshold);
    return kind.equals("STOP")
        ? (buy ? comparison >= 0 : comparison <= 0)
        : (buy ? comparison <= 0 : comparison >= 0);
  }

  private Pending get(UUID user, UUID id) {
    return db.query(select() + " WHERE p.user_id=? AND p.id=?", this::row, user, id).stream()
        .findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private String select() {
    return "SELECT p.*,c.symbol FROM derivative_pending_order p JOIN derivative_contract c ON"
               + " c.id=p.contract_id";
  }

  private Pending row(ResultSet r, int i) throws SQLException {
    return new Pending(
        r.getObject("id", UUID.class),
        r.getObject("contract_id", UUID.class),
        r.getString("symbol"),
        Action.valueOf(r.getString("action")),
        r.getInt("lots"),
        r.getString("kind"),
        r.getBigDecimal("threshold"),
        r.getString("status"),
        r.getInt("version"),
        r.getTimestamp("created_at").toInstant(),
        r.getObject("fill_id", UUID.class));
  }
}
