package com.stoxsim.market.news;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.*;
import com.stoxsim.finwiz.service.*;
import com.stoxsim.instrument.domain.MarketExchange;
import com.stoxsim.market.domain.MarketRegion;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
class NewsExplanationControllerTest {
    @Test void disabledProcessingAndMissingConsentNeverSendHeadlinesToAi() {
        var news=mock(NewsService.class);var ai=mock(FinwizService.class);var properties=new NewsProperties();
        var controller=new NewsExplanationController(news,properties,ai,mock(FinwizAnswerReports.class));
        assertThatThrownBy(()->controller.explain(null,new NewsExplanationController.Request(MarketRegion.INDIA,null,null,"https://example.com",UUID.randomUUID(),true))).isInstanceOf(ResponseStatusException.class);
        properties.setAiProcessingEnabled(true);
        assertThatThrownBy(()->controller.explain(null,new NewsExplanationController.Request(MarketRegion.INDIA,null,null,"https://example.com",UUID.randomUUID(),false))).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(news,ai);
    }
    @Test void arbitraryUrlCannotBecomeProviderEvidence() {
        var news=mock(NewsService.class);var ai=mock(FinwizService.class);var properties=new NewsProperties();properties.setAiProcessingEnabled(true);
        when(news.get(MarketRegion.INDIA,MarketExchange.NSE,"INFY")).thenReturn(new NewsResponse(NewsResponse.Status.AVAILABLE,"fixture",Instant.now(),
            List.of(new NewsResponse.Article("Provider headline","example.com","https://example.com/real",Instant.now())),""));
        var controller=new NewsExplanationController(news,properties,ai,mock(FinwizAnswerReports.class));
        assertThatThrownBy(()->controller.explain(null,new NewsExplanationController.Request(MarketRegion.INDIA,MarketExchange.NSE,"INFY","http://127.0.0.1/secret",UUID.randomUUID(),true)))
            .isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        verifyNoInteractions(ai);
    }
}
