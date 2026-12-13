package com.stoxsim.journal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/** Delivery-only weighted-average matching, consistent with Holding.buy; costs allocated on exits. */
public final class TradePerformanceMath {
    private TradePerformanceMath() {}
    public record Fill(UUID id, UUID instrument, String exchange, String symbol, String side, long quantity,
                       BigDecimal price, BigDecimal gross, BigDecimal charges, Instant at, String strategy) {}
    public record Exit(UUID tradeId, String exchange, String symbol, Instant at, long quantity,
                       BigDecimal grossProfit, BigDecimal entryCharges, BigDecimal exitCharges, BigDecimal netProfit,
                       boolean positionClosed, String strategy) {}
    public record Closed(String exchange, String symbol, Instant openedAt, Instant closedAt, BigDecimal netProfit, String strategy) {}
    public record Matched(List<Exit> exits, List<Closed> closed, int openPositions) {}
    public record Stats(int closedTrades, int wins, int losses, int breakeven, BigDecimal winRatePercent,
                        BigDecimal averageGain, BigDecimal averageLoss, BigDecimal expectancy) {}
    private static final class Position {
        long quantity;
        BigDecimal average = BigDecimal.ZERO, fees = BigDecimal.ZERO, cycleNet = BigDecimal.ZERO;
        Instant openedAt, previousAt;
        String strategy;
    }
    static BigDecimal money(BigDecimal n) { return n.setScale(4, RoundingMode.HALF_UP); }
    public static Matched match(List<Fill> fills) {
        Map<UUID, Position> positions = new HashMap<>();
        var exits = new ArrayList<Exit>(); var closed = new ArrayList<Closed>();
        Instant previous = null;
        for (var f : fills) {
            if (f.quantity() <= 0 || f.price() == null || f.price().signum() <= 0 || f.charges() == null || f.charges().signum() < 0
                || f.at() == null || f.gross() == null || f.gross().compareTo(money(f.price().multiply(BigDecimal.valueOf(f.quantity())))) != 0
                || (previous != null && f.at().isBefore(previous))) throw new IllegalArgumentException("Incomplete or inconsistent fill history");
            previous = f.at();
            var p = positions.computeIfAbsent(f.instrument(), ignored -> new Position());
            if (f.at().equals(p.previousAt))
                throw new IllegalArgumentException("Fill ordering is ambiguous");
            p.previousAt = f.at();
            if ("BUY".equals(f.side())) {
                if (p.quantity == 0) { p.openedAt=f.at(); p.strategy=f.strategy(); p.cycleNet=BigDecimal.ZERO; }
                else if (!Objects.equals(p.strategy, f.strategy())) p.strategy = null;
                long total = Math.addExact(p.quantity, f.quantity());
                p.average = p.average.multiply(BigDecimal.valueOf(p.quantity)).add(f.gross())
                    .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
                p.quantity = total; p.fees = p.fees.add(f.charges());
            } else if ("SELL".equals(f.side())) {
                if (p.quantity < f.quantity()) throw new IllegalArgumentException("An exit has no matching acquisition history");
                var entryFees = p.quantity == f.quantity() ? p.fees
                    : p.fees.multiply(BigDecimal.valueOf(f.quantity())).divide(BigDecimal.valueOf(p.quantity), 4, RoundingMode.HALF_UP);
                var gross = money(f.gross().subtract(p.average.multiply(BigDecimal.valueOf(f.quantity()))));
                var net = money(gross.subtract(entryFees).subtract(f.charges()));
                p.quantity -= f.quantity(); p.fees = p.fees.subtract(entryFees); p.cycleNet = p.cycleNet.add(net);
                exits.add(new Exit(f.id(), f.exchange(), f.symbol(), f.at(), f.quantity(), gross, entryFees, f.charges(), net, p.quantity == 0, p.strategy));
                if (p.quantity == 0) {
                    closed.add(new Closed(f.exchange(),f.symbol(),p.openedAt,f.at(),money(p.cycleNet),p.strategy));
                    p.average=BigDecimal.ZERO; p.fees=BigDecimal.ZERO;
                }
            } else throw new IllegalArgumentException("Unknown fill side");
        }
        return new Matched(List.copyOf(exits), List.copyOf(closed), (int) positions.values().stream().filter(p -> p.quantity > 0).count());
    }
    public static Stats statistics(List<Closed> closed) {
        int wins=0,losses=0; BigDecimal gains=BigDecimal.ZERO, loss=BigDecimal.ZERO, total=BigDecimal.ZERO;
        for (var c:closed) { total=total.add(c.netProfit()); if(c.netProfit().signum()>0) { wins++;gains=gains.add(c.netProfit()); }
            else if(c.netProfit().signum()<0) { losses++;loss=loss.add(c.netProfit()); } }
        int n=closed.size();
        return new Stats(n,wins,losses,n-wins-losses,n==0?null:BigDecimal.valueOf(wins*100L).divide(BigDecimal.valueOf(n),4,RoundingMode.HALF_UP),
            wins==0?null:gains.divide(BigDecimal.valueOf(wins),4,RoundingMode.HALF_UP),
            losses==0?null:loss.divide(BigDecimal.valueOf(losses),4,RoundingMode.HALF_UP),
            n==0?null:total.divide(BigDecimal.valueOf(n),4,RoundingMode.HALF_UP));
    }
}
