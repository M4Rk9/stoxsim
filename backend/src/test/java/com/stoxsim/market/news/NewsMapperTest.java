package com.stoxsim.market.news;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;

class NewsMapperTest {
    private final ObjectMapper json = new ObjectMapper();
    private final Instant now = Instant.parse("2026-11-15T12:00:00Z");
    @Test void excludesUnsafeUndatedFutureAndOldArticlesAndDeduplicates() {
        var rows = json.readTree("""
            [{"headline":"Valid sample","url":"https://example.com/story","created_at":"2026-11-14T12:00:00Z"},
             {"headline":"Duplicate","url":"https://example.com/story","created_at":"2026-11-14T12:00:00Z"},
             {"headline":"Script","url":"javascript:alert(1)","created_at":"2026-11-14T12:00:00Z"},
             {"headline":"Credentials","url":"https://user:secret@example.com/story","created_at":"2026-11-14T12:00:00Z"},
             {"headline":"Old","url":"https://example.com/old","created_at":"2026-10-14T12:00:00Z"},
             {"headline":"Future","url":"https://example.com/future","created_at":"2026-11-16T12:00:00Z"},
             {"headline":"Undated","url":"https://example.com/undated"}]
            """);
        var result = NewsMapper.map(rows, false, now);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().source()).isEqualTo("example.com");
        assertThat(result.getFirst().headline()).isEqualTo("Valid sample");
    }
    @Test void indiaUsesMillisecondPublicationTimeAndRejectsMissingTime() {
        var rows = json.readTree("[{\"heading\":\"Sample\",\"article_link\":\"https://upstox.com/news/sample\",\"published_time\":"
            + now.minusSeconds(60).toEpochMilli() + "},{\"heading\":\"Missing time\",\"article_link\":\"https://upstox.com/news/other\"}]");
        assertThat(NewsMapper.map(rows, true, now)).hasSize(1);
        assertThat(NewsMapper.map(rows, true, now).getFirst().publishedAt()).isEqualTo(now.minusSeconds(60));
    }
    @Test void missingProviderPayloadIsNotReportedAsNoNews() {
        assertThatThrownBy(() -> NewsMapper.map(json.readTree("{}"), false, now)).isInstanceOf(IllegalArgumentException.class);
        assertThat(NewsMapper.map(json.readTree("[]"), false, now)).isEmpty();
    }
    @Test void trackingParametersAndFragmentsDoNotDuplicateHeadlines() {
        var rows=json.readTree("""
            [{"headline":"One","url":"https://example.com/story?id=1&utm_source=one#part","created_at":"2026-11-14T12:00:00Z"},
             {"headline":"One again","url":"https://example.com/story?utm_source=two&id=1","created_at":"2026-11-14T12:00:00Z"},
             {"headline":"Another article","url":"https://example.com/story?id=2","created_at":"2026-11-14T12:00:00Z"}]
            """);
        assertThat(NewsMapper.map(rows,false,now)).hasSize(2);
    }
    @Test void imagesNeedExplicitPermissionAndAnApprovedHost() {
        var rows=json.readTree("[{\"heading\":\"Sample\",\"article_link\":\"https://upstox.com/news/sample\",\"published_time\":"
            +now.minusSeconds(60).toEpochMilli()+",\"thumbnail\":\"https://assets.upstox.com/content/assets/images/news/sample.webp\"}]");
        assertThat(NewsMapper.map(rows,true,now).getFirst().imageUrl()).isNull();
        assertThat(NewsMapper.map(rows,true,now,10,true).getFirst().imageUrl()).contains("assets.upstox.com");
        var hostile=json.readTree(rows.toString().replace("assets.upstox.com","127.0.0.1"));
        assertThat(NewsMapper.map(hostile,true,now,10,true).getFirst().imageUrl()).isNull();
    }
}
