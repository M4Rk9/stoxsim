package com.stoxsim.derivative;

import com.stoxsim.order.service.TradingValidationException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DerivativeReports {
  private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
  private final JdbcTemplate db;
  private final DerivativeTradingService trading;

  public DerivativeReports(JdbcTemplate db, DerivativeTradingService trading) {
    this.db = db;
    this.trading = trading;
  }

  public record History(
      List<DerivativeTradingService.Fill> items, long total, int page, int size) {}

  public record Day(LocalDate date, BigDecimal realizedPnl, long fills) {}

  public record Report(LocalDate from, LocalDate to, BigDecimal realizedPnl, List<Day> days) {}

  static void validate(LocalDate from, LocalDate to) {
    if (from == null
        || to == null
        || to.isBefore(from)
        || from.getYear() < 2000
        || to.getYear() > 2100
        || to.isAfter(from.plusYears(1)))
      throw new TradingValidationException("Choose a date range of at most one year.");
  }

  private Timestamp start(LocalDate day) {
    return Timestamp.from(day.atStartOfDay(ZONE).toInstant());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public History history(UUID user, LocalDate from, LocalDate to, int page, int size) {
    validate(from, to);
    if (page < 0 || page > 100000 || size < 1 || size > 100)
      throw new TradingValidationException("Invalid history page.");
    var begin = start(from);
    var end = start(to.plusDays(1));
    long total =
        db.queryForObject(
            "SELECT count(*) FROM derivative_fill WHERE user_id=? AND filled_at>=? AND filled_at<?",
            Long.class,
            user,
            begin,
            end);
    var items =
        db.query(
            """
SELECT f.*, c.symbol FROM derivative_fill f JOIN derivative_contract c ON c.id=f.contract_id
WHERE f.user_id=? AND f.filled_at>=? AND f.filled_at<? ORDER BY f.filled_at DESC,f.id DESC LIMIT ? OFFSET ?
""",
            trading::fill,
            user,
            begin,
            end,
            size,
            (long) page * size);
    return new History(items, total, page, size);
  }

  public Report report(UUID user, LocalDate from, LocalDate to) {
    validate(from, to);
    var days =
        db.query(
            """
SELECT (filled_at AT TIME ZONE 'Asia/Kolkata')::date AS day, sum(realized_pnl) AS pnl, count(*) AS fills
FROM derivative_fill WHERE user_id=? AND filled_at>=? AND filled_at<? GROUP BY day ORDER BY day
""",
            (r, i) ->
                new Day(
                    r.getObject("day", LocalDate.class),
                    r.getBigDecimal("pnl"),
                    r.getLong("fills")),
            user,
            start(from),
            start(to.plusDays(1)));
    return new Report(
        from,
        to,
        days.stream().map(Day::realizedPnl).reduce(BigDecimal.ZERO, BigDecimal::add),
        days);
  }

  public String export(UUID user, LocalDate from, LocalDate to) {
    var report = report(user, from, to);
    var csv = new StringBuilder("Date,Realized P&L INR,Executed fills\r\n");
    for (var day : report.days())
      csv.append(day.date())
          .append(',')
          .append(day.realizedPnl().toPlainString())
          .append(',')
          .append(day.fills())
          .append("\r\n");
    return csv.toString();
  }
}
