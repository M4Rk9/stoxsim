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
    private final NewsRequestGuard guard = new NewsRequestGuard();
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
        if (!settings.isCacheEnabled()) guard.clear();
        if (!(india ? settings.isUpstoxEnabled() : settings.isAlpacaEnabled()))
            return new NewsResponse(NewsResponse.Status.DISABLED, provider, now, List.of(),
                "News is not available for this market yet. Check company announcements and original reporting.");
        if (instrument.getInstrumentType() != InstrumentType.EQUITY && instrument.getInstrumentType() != InstrumentType.ETF)
            return new NewsResponse(NewsResponse.Status.UNAVAILABLE, provider, now, List.of(), "News is unavailable for this listing.");
        String key = provider + ":" + exchange + ":" + instrument.getInstrumentKey();
        if (settings.isCacheEnabled()) {
            var cached = guard.find(key, now);
            if (cached.isPresent()) return cached.get();
        }
        var lock = guard.stripe(key);
        if (!lock.tryLock()) return busy(provider, now);
        try {
            now = Instant.now();
            if (settings.isCacheEnabled()) {
                var cached = guard.find(key, now);
                if (cached.isPresent()) return cached.get();
            }
            if (!guard.tryAcquire(provider, now, settings.getRequestsPerMinute())) return busy(provider, now);
            try {
                var root = india ? upstox.get(instrument.getInstrumentKey())
                    : alpaca.getNews(instrument.getTradingSymbol(), now.minus(Duration.ofDays(7)));
                var items = root == null ? null : india ? root.path("data").get(instrument.getInstrumentKey()) : root.get("news");
                Instant checked = Instant.now();
                var articles = NewsMapper.map(items, india, checked, 10,
                    india ? settings.isUpstoxImagesEnabled() : settings.isAlpacaImagesEnabled());
                var result = new NewsResponse(articles.isEmpty() ? NewsResponse.Status.EMPTY : NewsResponse.Status.AVAILABLE,
                    provider, checked, articles, "Selected headlines from the past seven days. Coverage may be incomplete or delayed; read the original source.");
                if (settings.isCacheEnabled()) guard.store(key, result, checked);
                return result;
            } catch (RuntimeException exception) {
                // Never return provider errors, URLs with tokens, or credential-bearing exception text.
                return new NewsResponse(NewsResponse.Status.UNAVAILABLE, provider, Instant.now(), List.of(),
                    "News could not be checked just now. Try again later or consult original sources.");
            } finally {
                guard.release();
            }
        } finally {
            lock.unlock();
        }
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

    private NewsResponse busy(String provider, Instant now) {
        return new NewsResponse(NewsResponse.Status.UNAVAILABLE, provider, now, List.of(),
            "News requests are temporarily limited. Try again shortly or consult original sources.");
    }
}
