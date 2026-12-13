package com.stoxsim.market.news;

import com.stoxsim.instrument.domain.*;
import com.stoxsim.instrument.repository.TradableInstrumentRepository;
import com.stoxsim.market.domain.MarketRegion;
import com.stoxsim.market.provider.alpaca.AlpacaRestClient;
import com.stoxsim.market.provider.upstox.UpstoxNewsClient;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class NewsServiceTest {
    @Test void disabledNewsNeverCallsEitherProvider() {
        var repo = mock(TradableInstrumentRepository.class);
        var listing = mock(TradableInstrument.class);
        when(repo.findByMarketRegionAndExchangeAndTradingSymbolIgnoreCaseAndActiveTrue(MarketRegion.INDIA,MarketExchange.NSE,"TCS"))
            .thenReturn(Optional.of(listing));
        var upstox = mock(UpstoxNewsClient.class); var alpaca = mock(AlpacaRestClient.class);
        var service = new NewsService(repo,new NewsProperties(),upstox,alpaca);
        assertThat(service.get(MarketRegion.INDIA,MarketExchange.NSE,"TCS").status()).isEqualTo(NewsResponse.Status.DISABLED);
        verifyNoInteractions(upstox,alpaca);
    }
    @Test void providerFailuresAreUnavailableAndDoNotExposeExceptionDetails() {
        var repo = mock(TradableInstrumentRepository.class); var listing = mock(TradableInstrument.class);
        when(repo.findByMarketRegionAndExchangeAndTradingSymbolIgnoreCaseAndActiveTrue(MarketRegion.INDIA,MarketExchange.NSE,"TCS"))
            .thenReturn(Optional.of(listing));
        when(listing.getInstrumentType()).thenReturn(InstrumentType.EQUITY);
        when(listing.getInstrumentKey()).thenReturn("NSE_EQ|TEST");
        var upstox = mock(UpstoxNewsClient.class); var alpaca = mock(AlpacaRestClient.class);
        when(upstox.get("NSE_EQ|TEST")).thenThrow(new IllegalStateException("sensitive-provider-diagnostic"));
        var properties = new NewsProperties(); properties.setUpstoxEnabled(true);
        var result = new NewsService(repo,properties,upstox,alpaca).get(MarketRegion.INDIA,MarketExchange.NSE,"TCS");
        assertThat(result.status()).isEqualTo(NewsResponse.Status.UNAVAILABLE);
        assertThat(result.message()).doesNotContain("sensitive-provider-diagnostic");
        assertThat(result.articles()).isEmpty(); verifyNoInteractions(alpaca);
    }
    @Test void authorizedCacheReusesHeadlinesButDisabledProviderNeverServesCachedData() {
        var repo = mock(TradableInstrumentRepository.class);
        var listing = mock(TradableInstrument.class);
        when(repo.findByMarketRegionAndExchangeAndTradingSymbolIgnoreCaseAndActiveTrue(MarketRegion.INDIA,MarketExchange.NSE,"TCS"))
            .thenReturn(Optional.of(listing));
        when(listing.getInstrumentType()).thenReturn(InstrumentType.EQUITY);
        when(listing.getInstrumentKey()).thenReturn("NSE_EQ|TEST");
        var upstox = mock(UpstoxNewsClient.class);
        var alpaca = mock(AlpacaRestClient.class);
        var json = new tools.jackson.databind.ObjectMapper();
        var payload = json.readTree("{\"data\":{\"NSE_EQ|TEST\":[]}}");
        when(upstox.get("NSE_EQ|TEST")).thenReturn(payload);
        var properties = new NewsProperties();
        properties.setUpstoxEnabled(true);
        properties.setCacheEnabled(true);
        var service = new NewsService(repo,properties,upstox,alpaca);
        var first = service.get(MarketRegion.INDIA,MarketExchange.NSE,"TCS");
        assertThat(first.status()).isEqualTo(NewsResponse.Status.EMPTY);
        assertThat(service.get(MarketRegion.INDIA,MarketExchange.NSE,"TCS")).isEqualTo(first);
        properties.setUpstoxEnabled(false);
        assertThat(service.get(MarketRegion.INDIA,MarketExchange.NSE,"TCS").status()).isEqualTo(NewsResponse.Status.DISABLED);
        verify(upstox,times(1)).get("NSE_EQ|TEST");
        verifyNoInteractions(alpaca);
    }

    @Test void marketNewsRespectsPermissionsCachesAndNeverCrossesProviders() {
        var repo=mock(TradableInstrumentRepository.class);
        var upstox=mock(UpstoxNewsClient.class); var alpaca=mock(AlpacaRestClient.class);
        var properties=new NewsProperties();
        var service=new NewsService(repo,properties,upstox,alpaca);
        assertThat(service.market(MarketRegion.INDIA).status()).isEqualTo(NewsResponse.Status.DISABLED);
        assertThat(service.market(MarketRegion.UNITED_STATES).status()).isEqualTo(NewsResponse.Status.DISABLED);
        verifyNoInteractions(repo,upstox,alpaca);
        properties.setAlpacaEnabled(true);
        when(alpaca.getMarketNews(any())).thenReturn(new tools.jackson.databind.ObjectMapper().readTree("{\"news\":[]}"));
        assertThat(service.market(MarketRegion.UNITED_STATES).status()).isEqualTo(NewsResponse.Status.EMPTY);
        service.market(MarketRegion.UNITED_STATES);
        verify(alpaca,times(1)).getMarketNews(any());
        verifyNoInteractions(repo,upstox);
    }
    @Test void indiaBasketDeduplicatesAcrossListingsAndReportsCoverage() {
        var repo=mock(TradableInstrumentRepository.class);
        var upstox=mock(UpstoxNewsClient.class); var alpaca=mock(AlpacaRestClient.class);
        for(String symbol:java.util.List.of("TCS","INFY")) {
            var instrument=mock(TradableInstrument.class);
            when(instrument.getInstrumentKey()).thenReturn("NSE_EQ|"+symbol);
            when(repo.findByMarketRegionAndExchangeAndTradingSymbolIgnoreCaseAndActiveTrue(MarketRegion.INDIA,MarketExchange.NSE,symbol)).thenReturn(Optional.of(instrument));
        }
        long published=java.time.Instant.now().minusSeconds(60).toEpochMilli();
        var mapper=new tools.jackson.databind.ObjectMapper();
        var root=mapper.createObjectNode();var data=root.putObject("data");
        for(String symbol:java.util.List.of("TCS","INFY")) data.putArray("NSE_EQ|"+symbol).addObject()
            .put("heading","Example sector report").put("article_link","https://example.com/report?utm_source="+symbol).put("published_time",published);
        when(upstox.get("NSE_EQ|TCS,NSE_EQ|INFY")).thenReturn(root);
        var properties=new NewsProperties();properties.setUpstoxEnabled(true);
        var response=new NewsService(repo,properties,upstox,alpaca).market(MarketRegion.INDIA);
        assertThat(response.status()).isEqualTo(NewsResponse.Status.AVAILABLE);
        assertThat(response.articles()).hasSize(1);
        assertThat(response.message()).contains("Selected NSE-company","Not all-market");
        verifyNoInteractions(alpaca);
    }
    @Test void malformedBriefingIsUnavailableRatherThanAnEmptyNewsDay() {
        var repo=mock(TradableInstrumentRepository.class);
        var upstox=mock(UpstoxNewsClient.class);var alpaca=mock(AlpacaRestClient.class);
        var properties=new NewsProperties();properties.setAlpacaEnabled(true);
        when(alpaca.getMarketNews(any())).thenReturn(new tools.jackson.databind.ObjectMapper().createObjectNode());
        assertThat(new NewsService(repo,properties,upstox,alpaca).market(MarketRegion.UNITED_STATES).status()).isEqualTo(NewsResponse.Status.UNAVAILABLE);
        verifyNoInteractions(upstox);
    }
}
