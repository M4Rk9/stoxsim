package com.stoxsim.market.news;

import java.net.URI;
import java.time.Instant;
import java.time.Duration;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Provider text is data, never HTML or an instruction to the AI. */
public final class NewsMapper {
    private NewsMapper() {}
    public static List<NewsResponse.Article> map(JsonNode items, boolean india, Instant now) {
        return map(items, india, now, 10);
    }
    public static List<NewsResponse.Article> map(JsonNode items, boolean india, Instant now, int limit) {
        return map(items, india, now, limit, false);
    }
    public static List<NewsResponse.Article> map(JsonNode items, boolean india, Instant now, int limit, boolean imagesAllowed) {
        if (items == null || !items.isArray()) throw new IllegalArgumentException("Missing news list");
        var articles = new LinkedHashMap<String, NewsResponse.Article>();
        int examined = 0;
        for (JsonNode item : items) {
            if (++examined > 50) break;
            try {
                String title = item.path(india ? "heading" : "headline").asText("").strip();
                String link = item.path(india ? "article_link" : "url").asText("").strip();
                URI uri = URI.create(link);
                String host = uri.getHost();
                if (title.isBlank() || title.length() > 500 || link.length() > 2048
                    || !"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || !host.contains(".") || uri.getRawUserInfo() != null || uri.getPort() != -1
                    || host.endsWith(".local") || host.matches("[0-9.]+")) continue;
                Instant published = india
                    ? Instant.ofEpochMilli(item.path("published_time").asLong(0))
                    : Instant.parse(item.path("created_at").asText(""));
                if (published.isAfter(now) || published.isBefore(now.minus(Duration.ofDays(7)))) continue;
                // Destination domain is verifiable attribution; do not infer an author or publisher.
                String image = imagesAllowed ? image(item, india) : null;
                articles.putIfAbsent(canonical(uri), new NewsResponse.Article(title, host, link, published, image,
                    image == null ? null : "Image supplied with the original report via " + (india ? "Upstox" : "Alpaca") + "; see source for credits."));
            } catch (IllegalArgumentException | java.time.DateTimeException ignored) {
                // Incomplete, unsafe or malformed articles do not become fabricated news.
            }
        }
        return articles.values().stream().sorted(Comparator.comparing(NewsResponse.Article::publishedAt).reversed())
            .limit(Math.min(30, Math.max(1, limit))).toList();
    }
    private static String image(JsonNode item, boolean india) {
        if (india) return safeImage(item.path("thumbnail").asText(""), "assets.upstox.com");
        var images = item.path("images");
        if (!images.isArray()) return null;
        for (JsonNode candidate : images) {
            String url = safeImage(candidate.path("url").asText(""), "cdn.benzinga.com");
            if (url != null) return url;
        }
        return null;
    }
    private static String safeImage(String value, String allowedHost) {
        try {
            URI uri = URI.create(value);
            if (value.length() > 2048 || !"https".equals(uri.getScheme()) || !allowedHost.equals(uri.getHost())
                || uri.getRawUserInfo() != null || uri.getPort() != -1 || uri.getQuery() != null || uri.getFragment() != null
                || uri.getPath() == null || !uri.getPath().matches("(?i).+\\.(?:webp|avif|png|jpe?g)")) return null;
            if (allowedHost.equals("assets.upstox.com") && !uri.getPath().startsWith("/content/assets/images/news/")) return null;
            return value;
        } catch (IllegalArgumentException ignored) { return null; }
    }
    static String canonical(URI uri) {
        // Only remove tracking fields; retain meaningful article query identifiers.
        String query = uri.getRawQuery();
        String filtered = query == null ? "" : java.util.Arrays.stream(query.split("&"))
            .filter(p -> !p.toLowerCase(java.util.Locale.ROOT).matches("(?:utm_[^=]*|fbclid|gclid)=.*"))
            .sorted().collect(java.util.stream.Collectors.joining("&"));
        return uri.getHost().toLowerCase(java.util.Locale.ROOT) + uri.getRawPath() + (filtered.isEmpty() ? "" : "?" + filtered);
    }
}
