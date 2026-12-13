package com.stoxsim.derivative;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import com.stoxsim.market.data.Candle;
import com.stoxsim.market.provider.upstox.UpstoxHistoricalCandleClient;
import org.junit.jupiter.api.Test;
class DerivativeMarketDataTest {
    @Test void malformedFutureAndOldCandlesAreExcludedWithoutBreakingValidHistory() {
        Instant now=Instant.parse("2026-12-12T09:00:00Z"); UUID id=UUID.randomUUID();
        var catalog=mock(DerivativeCatalog.class);var client=mock(UpstoxHistoricalCandleClient.class);
        when(catalog.activeSnapshot(id)).thenReturn(Optional.of(new DerivativeCatalog.Contract(id,"NSE_FO|1","NSE_INDEX|Nifty 50","TEST",DerivativeCatalog.Kind.CE,LocalDate.of(2026,12,31),50,new BigDecimal("0.05"),new BigDecimal("25000"))));
        var rows=new ArrayList<Candle>();rows.add(null);rows.add(bar(null,10L));rows.add(bar(now.minusSeconds(120),-1L));
        rows.add(bar(now.plusSeconds(60),1L));rows.add(bar(now.minusSeconds(10*86400),1L));
        rows.add(bar(now.minusSeconds(60),100L));rows.add(bar(now.minusSeconds(60),100L));
        when(client.getRange(anyString(),anyString(),anyInt(),any(),any())).thenReturn(rows);
        var service=new DerivativeMarketData(catalog,client,Clock.fixed(now,ZoneOffset.UTC));
        assertThat(service.history(id,false,"1m").candles()).hasSize(1);
        verify(client).getRange("NSE_FO|1","minutes",1,LocalDate.of(2026,12,7),LocalDate.of(2026,12,12));
    }
    Candle bar(Instant time,Long volume) {return new Candle(time,new BigDecimal("10"),new BigDecimal("12"),new BigDecimal("8"),new BigDecimal("11"),volume);}
}
