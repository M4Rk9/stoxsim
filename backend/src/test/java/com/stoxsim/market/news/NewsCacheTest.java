package com.stoxsim.market.news;
import static org.assertj.core.api.Assertions.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
class NewsCacheTest {
    static class Time extends Clock {
        Instant now=Instant.parse("2026-12-12T10:00:00Z");
        public Instant instant(){return now;} public ZoneId getZone(){return ZoneOffset.UTC;} public Clock withZone(ZoneId zone){return this;}
    }
    NewsResponse response(Instant now){return new NewsResponse(NewsResponse.Status.EMPTY,"fixture",now,List.of(),"No headlines");}
    @Test void cachesSuccessfulAndFailedRequestsWithSeparateExpiry() {
        var time=new Time();var cache=new NewsCache(time);var count=new AtomicInteger();
        var fetch=(java.util.function.Supplier<NewsResponse>)()->{count.incrementAndGet();return response(time.now);};
        var first=cache.get("key","fixture",fetch);assertThat(cache.get("key","fixture",fetch)).isSameAs(first);assertThat(count.get()).isEqualTo(1);
        time.now=time.now.plusSeconds(301);cache.get("key","fixture",fetch);assertThat(count.get()).isEqualTo(2);
        cache.get("error","fixture",()->{throw new IllegalStateException("secret");});
        assertThat(cache.get("error","fixture",fetch).message()).doesNotContain("secret");assertThat(count.get()).isEqualTo(2);
        time.now=time.now.plusSeconds(61);cache.get("error","fixture",fetch);assertThat(count.get()).isEqualTo(3);
    }
    @Test void uniqueSymbolsCannotBypassProviderBudget() {
        var time=new Time();var cache=new NewsCache(time);var count=new AtomicInteger();
        for(int i=0;i<25;i++)cache.get("key"+i,"fixture",()->{count.incrementAndGet();return response(time.now);});
        assertThat(count.get()).isEqualTo(24);
        time.now=time.now.plusSeconds(60);cache.get("next","fixture",()->{count.incrementAndGet();return response(time.now);});assertThat(count.get()).isEqualTo(25);
    }
    @Test void concurrentMissesDoNotFanOutProviderRequests() throws Exception {
        var time=new Time();var cache=new NewsCache(time);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        try(var executor=Executors.newSingleThreadExecutor()) {
            var first=executor.submit(()->cache.get("key","fixture",()->{entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}return response(time.now);}));
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            try { assertThat(cache.get("key","fixture",()->{throw new AssertionError("duplicate call");}).status()).isEqualTo(NewsResponse.Status.UNAVAILABLE); }
            finally {release.countDown();}
            assertThat(first.get(5,TimeUnit.SECONDS).status()).isEqualTo(NewsResponse.Status.EMPTY);
        }
    }
}
