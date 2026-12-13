package com.stoxsim.market.news;

import java.util.UUID;
import com.stoxsim.finwiz.service.FinwizService;
import com.stoxsim.finwiz.service.FinwizAnswerReports;
import com.stoxsim.instrument.domain.MarketExchange;
import com.stoxsim.market.domain.MarketRegion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/finwiz/news")
public class NewsExplanationController {
    public record Request(@NotNull MarketRegion region, MarketExchange exchange, @Size(max=100) String symbol,
                          @NotBlank @Size(max=2048) String articleUrl, @NotNull UUID requestId, boolean shareHeadline) {}
    private final NewsService news;
    private final NewsProperties properties;
    private final FinwizService finwiz;
    private final FinwizAnswerReports reports;
    public NewsExplanationController(NewsService news, NewsProperties properties, FinwizService finwiz, FinwizAnswerReports reports) {
        this.news=news; this.properties=properties; this.finwiz=finwiz; this.reports=reports;
    }
    @PostMapping public ResponseEntity<?> explain(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Request request) {
        if (!request.shareHeadline()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Allow sharing this headline with Finwiz to continue");
        if (!properties.isAiProcessingEnabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
            "AI news explanations are not enabled for this news feed. Read the original source.");
        boolean company = request.symbol() != null && !request.symbol().isBlank();
        if (company != (request.exchange() != null)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a complete listing or a market briefing");
        var feed = company ? news.get(request.region(), request.exchange(), request.symbol()) : news.market(request.region());
        var article = feed.articles().stream().filter(a -> a.url().equals(request.articleUrl())).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "This headline is no longer available. Refresh the briefing."));
        UUID user = UUID.fromString(jwt.getSubject());
        // The URL is only an identifier in the fetched feed; never make an HTTP request to it.
        var response = reports.attachReceipt(user, finwiz.explainNews(user, article, request.requestId()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
