package com.stoxsim.market.news;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.stoxsim.instrument.domain.MarketExchange;
import com.stoxsim.instrument.domain.InstrumentType;
import com.stoxsim.instrument.repository.TradableInstrumentRepository;
import com.stoxsim.market.domain.MarketRegion;
import com.stoxsim.market.provider.upstox.UpstoxNewsClient;
import com.stoxsim.market.provider.alpaca.AlpacaRestClient;

@Service
public class NewsService {
    private final NewsCache cache = new NewsCache(java.time.Clock.systemUTC());
    private final TradableInstrumentRepository instruments;
    private final NewsProperties settings;
    private final UpstoxNewsClient upstox;
    private final AlpacaRestClient alpaca;
    public NewsService(TradableInstrumentRepository instruments, NewsProperties settings,
                       UpstoxNewsClient upstox, AlpacaRestClient alpaca) {
        this.instruments = instruments; this.settings = settings; this.upstox = upstox; this.alpaca = alpaca;
    }
    public NewsResponse get(MarketRegion region, MarketExchange exchange, String symbol) {
        if (symbol.length() > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid listing");
        var instrument = instruments.findByMarketRegionAndExchangeAndTradingSymbolIgnoreCaseAndActiveTrue(region, exchange, symbol)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instrument not found"));
        boolean india = region == MarketRegion.INDIA;
        String provider = india ? "Upstox" : "Alpaca";
        Instant now = Instant.now();
        if (!(india ? settings.isUpstoxEnabled() : settings.isAlpacaEnabled()))
            return new NewsResponse(NewsResponse.Status.DISABLED, provider, now, List.of(),
                "News is not available for this market yet. Check company announcements and original reporting.");
        if (instrument.getInstrumentType() != InstrumentType.EQUITY && instrument.getInstrumentType() != InstrumentType.ETF)
            return new NewsResponse(NewsResponse.Status.UNAVAILABLE, provider, now, List.of(), "News is unavailable for this listing.");
        return cache.get(region + ":" + instrument.getInstrumentKey(), provider, () -> {
            var checked = Instant.now();
            var root = india ? upstox.get(instrument.getInstrumentKey())
                : alpaca.getNews(instrument.getTradingSymbol(), checked.minus(Duration.ofDays(7)));
            var items = root == null ? null : india ? root.path("data").get(instrument.getInstrumentKey()) : root.get("news");
            return response(provider, checked, NewsMapper.map(items, india, checked, 10, india ? settings.isUpstoxImagesEnabled() : settings.isAlpacaImagesEnabled()),
                "Selected headlines from the past seven days. Cached for up to five minutes; coverage may be incomplete or delayed. Read the original source.");
        });
    }

    /** Upstox has no general-news endpoint. This is explicitly a selected-company basket. */
    public NewsResponse market(MarketRegion region) {
        boolean india = region == MarketRegion.INDIA;
        String provider = india ? "Upstox" : "Alpaca";
        if (!(india ? settings.isUpstoxEnabled() : settings.isAlpacaEnabled()))
            return new NewsResponse(NewsResponse.Status.DISABLED, provider, Instant.now(), List.of(),
                "News is not available for this market yet. Consult original reporting and official announcements.");
        return cache.get(region + ":briefing", provider, () -> {
            Instant now = Instant.now();
            if (!india) {
                var root = alpaca.getMarketNews(now.minus(Duration.ofDays(7)));
                return response(provider, now, NewsMapper.map(root == null ? null : root.get("news"), false, now, 30, settings.isAlpacaImagesEnabled()),
                    "Latest available provider headlines across US stocks and crypto; not exhaustive market coverage. Cached up to five minutes.");
            }
            var keys = List.of("RELIANCE", "TCS", "INFY", "HDFCBANK", "ICICIBANK", "ITC", "LT", "SUNPHARMA", "TATASTEEL", "BHARTIARTL")
                .stream().map(symbol -> instruments.findByMarketRegionAndExchangeAndTradingSymbolIgnoreCaseAndActiveTrue(region, MarketExchange.NSE, symbol))
                .flatMap(java.util.Optional::stream).map(i -> i.getInstrumentKey()).distinct().toList();
            if (keys.isEmpty()) throw new IllegalStateException("No briefing instruments");
            var root = upstox.get(String.join(",", keys));
            var data = root == null ? null : root.get("data");
            if (data == null || !data.isObject()) throw new IllegalArgumentException("Missing news data");
            var merged = new java.util.LinkedHashMap<String, NewsResponse.Article>();
            boolean hasList = false;
            for (String key : keys) {
                var items = data.get(key);
                if (items != null && items.isArray()) {
                    hasList = true;
                    NewsMapper.map(items, true, now, 10, settings.isUpstoxImagesEnabled())
                        .forEach(article -> merged.putIfAbsent(NewsMapper.canonical(java.net.URI.create(article.url())), article));
                }
            }
            if (!hasList) throw new IllegalArgumentException("Missing briefing lists");
            var articles = merged.values().stream().sorted(java.util.Comparator.comparing(NewsResponse.Article::publishedAt).reversed()).limit(30).toList();
            return response(provider, now, articles,
                "Selected NSE-company briefing: RELIANCE, TCS, INFY, HDFCBANK, ICICIBANK, ITC, LT, SUNPHARMA, TATASTEEL and BHARTIARTL where listed. Not all-market, sector or economic coverage. Cached up to five minutes.");
        });
    }
    private NewsResponse response(String provider, Instant now, List<NewsResponse.Article> articles, String message) {
        return new NewsResponse(articles.isEmpty() ? NewsResponse.Status.EMPTY : NewsResponse.Status.AVAILABLE, provider, now, articles, message);
    }
}
