package com.stoxsim.journal;
import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
class TradePerformanceMathTest {
    final UUID instrument=UUID.randomUUID();
    TradePerformanceMath.Fill fill(String side,long quantity,String price,String fees,int time,String strategy) {
        var p=new BigDecimal(price);
        return new TradePerformanceMath.Fill(UUID.randomUUID(),instrument,"NSE","TEST",side,quantity,p,
            p.multiply(BigDecimal.valueOf(quantity)),new BigDecimal(fees),Instant.EPOCH.plusSeconds(time),strategy);
    }
    @Test void partialExitsAllocateEntryCostsAndOnlyFinalCloseCountsAsWin() {
        var result=TradePerformanceMath.match(List.of(fill("BUY",10,"100","10",1,"thesis"),fill("SELL",4,"110","4",2,null),fill("SELL",6,"90","6",3,null)));
        assertThat(result.exits()).extracting(e->e.netProfit().toPlainString()).containsExactly("32.0000","-72.0000");
        assertThat(result.exits()).extracting(TradePerformanceMath.Exit::positionClosed).containsExactly(false,true);
        assertThat(result.closed()).hasSize(1);
        assertThat(result.closed().getFirst().netProfit()).isEqualByComparingTo("-40");
        assertThat(result.closed().getFirst().strategy()).isEqualTo("thesis");
        var stats=TradePerformanceMath.statistics(result.closed());
        assertThat(stats.wins()).isZero();assertThat(stats.losses()).isEqualTo(1);
        assertThat(stats.expectancy()).isEqualByComparingTo("-40");assertThat(stats.averageGain()).isNull();
    }
    @Test void openPositionsNeverManufactureClosedTradeStatistics() {
        var result=TradePerformanceMath.match(List.of(fill("BUY",3,"100","1",1,null),fill("SELL",1,"110","0",2,null)));
        assertThat(result.openPositions()).isEqualTo(1);assertThat(result.closed()).isEmpty();
        assertThat(result.exits().getFirst().entryCharges()).isEqualByComparingTo("0.3333");
        assertThat(TradePerformanceMath.statistics(result.closed()).expectancy()).isNull();
    }
    @Test void matchingUsesWeightedAverageAndKeepsFeeRemainders() {
        var result=TradePerformanceMath.match(List.of(fill("BUY",3,"100","1",1,"a"),fill("SELL",1,"110","0",2,null),
            fill("BUY",2,"200","2",3,"b"),fill("SELL",4,"150","1",4,null)));
        assertThat(result.closed().getFirst().netProfit()).isEqualByComparingTo("6");
        assertThat(result.closed().getFirst().strategy()).isNull();
        assertThat(result.exits().stream().map(TradePerformanceMath.Exit::entryCharges).reduce(BigDecimal.ZERO,BigDecimal::add)).isEqualByComparingTo("3");
    }
    @Test void resetsAfterFlatAndSeparatesListingIdentifiers() {
        var rows=new ArrayList<>(List.of(fill("BUY",1,"100","0",1,"a"),fill("SELL",1,"120","0",2,null),fill("BUY",1,"100","0",3,"b"),fill("SELL",1,"100","0",4,null)));
        var result=TradePerformanceMath.match(rows);var stats=TradePerformanceMath.statistics(result.closed());
        assertThat(stats.closedTrades()).isEqualTo(2);assertThat(stats.breakeven()).isEqualTo(1);
        assertThat(stats.winRatePercent()).isEqualByComparingTo("50");assertThat(stats.expectancy()).isEqualByComparingTo("10");
        var foreign=fill("SELL",1,"100","0",5,null);
        rows.add(new TradePerformanceMath.Fill(foreign.id(),UUID.randomUUID(),"BSE","TEST",foreign.side(),foreign.quantity(),foreign.price(),foreign.gross(),foreign.charges(),foreign.at(),null));
        assertThatThrownBy(()->TradePerformanceMath.match(rows)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsMissingAcquisitionsAmbiguousOrderingAndInvalidAmounts() {
        assertThatThrownBy(()->TradePerformanceMath.match(List.of(fill("SELL",1,"100","0",1,null)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->TradePerformanceMath.match(List.of(fill("BUY",1,"100","0",1,null),fill("SELL",1,"100","0",1,null)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->TradePerformanceMath.match(List.of(fill("BUY",1,"100","0",1,null),fill("BUY",2,"100.0001","0",1,null)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->TradePerformanceMath.match(List.of(fill("BUY",1,"100","-1",1,null)))).isInstanceOf(IllegalArgumentException.class);
    }
}
