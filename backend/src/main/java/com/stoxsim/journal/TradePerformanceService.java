package com.stoxsim.journal;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import com.stoxsim.account.repository.VirtualAccountRepository;
import com.stoxsim.portfolio.service.PortfolioHistoryCollector;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TradePerformanceService {
    public record Period(LocalDate start, BigDecimal realizedNetProfit, long exits) {}
    public record Strategy(String reflectionId, TradePerformanceMath.Stats statistics) {}
    public record Report(String status, String currency, String timezone, LocalDate from, LocalDate to,
        BigDecimal realizedNetProfit, TradePerformanceMath.Stats statistics, int openPositions, int totalExits,
        int page, int size, List<TradePerformanceMath.Exit> exits, List<Period> weeks, List<Period> months,
        List<Strategy> strategies, String methodology) {}
    private final JdbcTemplate db;
    private final VirtualAccountRepository accounts;
    public TradePerformanceService(JdbcTemplate db, VirtualAccountRepository accounts) { this.db=db;this.accounts=accounts; }
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ, timeout=15)
    public Report report(UUID user, UUID accountId, LocalDate from, LocalDate to, String symbol, int page, int size) {
        var account=accounts.findOwnedById(user,accountId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Account not found"));
        if(from==null || to==null || from.getYear()<2000 || to.getYear()>2100 || to.isBefore(from) || to.isAfter(from.plusYears(1))
            || page<0 || page>10000 || size<1 || size>100 || (symbol!=null && symbol.length()>100))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a date range up to one year and a valid page");
        ZoneId zone=PortfolioHistoryCollector.zone(account.getMarketRegion());
        Instant begin=from.atStartOfDay(zone).toInstant(),end=to.plusDays(1).atStartOfDay(zone).toInstant();
        // Include acquisitions before the requested period. Never match using a paginated suffix of fills.
        var fills=db.query("""
            SELECT t.*,i.exchange,i.trading_symbol,i.currency,r.strategy
            FROM trade t JOIN instrument i ON i.id=t.instrument_id
            LEFT JOIN (
              SELECT order_id,CASE WHEN count(*)=1 THEN min(id::text) ELSE NULL END AS strategy
              FROM decision_reflection WHERE user_id=? AND account_id=? AND order_id IS NOT NULL GROUP BY order_id
            ) r ON r.order_id=t.order_id
            WHERE t.account_id=? AND t.executed_at<? ORDER BY t.executed_at,t.id LIMIT 10001
            """,(r,n)-> {
                if(!account.getCurrency().equals(r.getString("currency"))) throw new ResponseStatusException(HttpStatus.CONFLICT,"Mixed-currency fill history is unsupported");
                return new TradePerformanceMath.Fill(r.getObject("id",UUID.class),r.getObject("instrument_id",UUID.class),r.getString("exchange"),
                    r.getString("trading_symbol"),r.getString("side"),r.getLong("quantity"),r.getBigDecimal("price"),r.getBigDecimal("gross_value"),
                    r.getBigDecimal("charges"),r.getTimestamp("executed_at").toInstant(),r.getString("strategy"));
            },user,accountId,accountId,Timestamp.from(end));
        if(fills.size()>10000) throw new ResponseStatusException(HttpStatus.CONFLICT,"This account exceeds the 10,000-fill analysis limit; no partial statistics were calculated");
        TradePerformanceMath.Matched matched;
        try { matched=TradePerformanceMath.match(fills); }
        catch(IllegalArgumentException|ArithmeticException incomplete) { throw new ResponseStatusException(HttpStatus.CONFLICT,"Fill history is incomplete or ambiguous; performance is unavailable"); }
        String filter=symbol==null?"":symbol.strip();
        var exits=matched.exits().stream().filter(e->!e.at().isBefore(begin) && (filter.isEmpty()||e.symbol().equalsIgnoreCase(filter))).toList();
        var closed=matched.closed().stream().filter(c->!c.closedAt().isBefore(begin) && (filter.isEmpty()||c.symbol().equalsIgnoreCase(filter))).toList();
        var strategyGroups=new TreeMap<String,List<TradePerformanceMath.Closed>>();
        closed.forEach(c->strategyGroups.computeIfAbsent(c.strategy()==null?"UNATTRIBUTED":c.strategy(), ignored->new ArrayList<>()).add(c));
        var strategies=strategyGroups.entrySet().stream().map(e->new Strategy(e.getKey(),TradePerformanceMath.statistics(e.getValue()))).toList();
        var total=exits.stream().map(TradePerformanceMath.Exit::netProfit).reduce(BigDecimal.ZERO,BigDecimal::add);
        var descending=new ArrayList<>(exits);Collections.reverse(descending);
        int start=(int)Math.min((long)page*size,descending.size());
        return new Report(fills.isEmpty()?"NO_TRADES":"READY",account.getCurrency(),zone.getId(),from,to,total,TradePerformanceMath.statistics(closed),matched.openPositions(),exits.size(),page,size,
            List.copyOf(descending.subList(start,Math.min(start+size,descending.size()))),periods(exits,zone,true),periods(exits,zone,false),strategies,
            "Delivery equities/ETFs only, matched per listing using the trading engine's rounded weighted-average price. Realized P&L includes partial exits and allocated entry/exit charges. "
            +"Win rate and expectancy use complete flat-to-flat position cycles closed in the selected dates (all costs, including earlier partial exits). Expectancy is currency per closed cycle, not R. "
            +"Deposits and rewards are not profit; currencies and F&O are not combined. Unclosed positions are excluded from win/loss statistics. "
            +"Strategy attribution requires all acquisition fills in a cycle to link uniquely to the same journal note; otherwise unattributed. "
            +"Equity curves and drawdown use separately observed portfolio history, not reconstructed prices. Open-position count is account-wide at the range end.");
    }
    private List<Period> periods(List<TradePerformanceMath.Exit> exits,ZoneId zone,boolean weekly) {
        var groups=new TreeMap<LocalDate,List<TradePerformanceMath.Exit>>();
        for(var exit:exits) { var day=exit.at().atZone(zone).toLocalDate();
            var start=weekly?day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)):day.withDayOfMonth(1);
            groups.computeIfAbsent(start,ignored->new ArrayList<>()).add(exit); }
        return groups.entrySet().stream().map(e->new Period(e.getKey(),e.getValue().stream().map(TradePerformanceMath.Exit::netProfit).reduce(BigDecimal.ZERO,BigDecimal::add),e.getValue().size())).toList();
    }
}
