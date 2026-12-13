package com.stoxsim.market.api;
import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import com.stoxsim.market.data.MarketDataStatus;
import org.junit.jupiter.api.Test;
class MarketBreadthTest {
    @Test void breadthUsesFullUsableSampleExcludesBadTimesAndNeverCountsDuplicates() {
        var now=Instant.now().minusSeconds(1);
        var up=mover("up",1,MarketDataStatus.CLOSED,now);
        var value=MarketMoversResponse.Breadth.from(List.of(up,up,mover("down",-1,MarketDataStatus.LIVE,now),mover("flat",0,MarketDataStatus.LIVE,now),
            mover("stale",3,MarketDataStatus.STALE,now),mover("future",2,MarketDataStatus.LIVE,now.plusSeconds(3600))),100);
        assertThat(value.advancing()).isEqualTo(1);assertThat(value.declining()).isEqualTo(1);assertThat(value.unchanged()).isEqualTo(1);
        assertThat(value.covered()).isEqualTo(3);assertThat(value.expected()).isEqualTo(100);assertThat(value.oldestQuote()).isEqualTo(now);
    }
    MarketMoverResponse mover(String id,int change,MarketDataStatus status,Instant at) {
        return new MarketMoverResponse(id,id,id,"NSE",BigDecimal.TEN,BigDecimal.valueOf(change),BigDecimal.valueOf(change),1L,status,at);
    }
}
