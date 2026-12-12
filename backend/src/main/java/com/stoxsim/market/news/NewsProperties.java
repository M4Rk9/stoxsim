package com.stoxsim.market.news;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Separate from quote permissions: enable only with headline display rights. */
@Component
@ConfigurationProperties(prefix = "stoxsim.news")
public class NewsProperties {
    private boolean upstoxEnabled;
    private boolean alpacaEnabled;
    private boolean cacheEnabled;
    private int requestsPerMinute = 20;
    public boolean isUpstoxEnabled() { return upstoxEnabled; }
    public void setUpstoxEnabled(boolean value) { upstoxEnabled = value; }
    public boolean isAlpacaEnabled() { return alpacaEnabled; }
    public void setAlpacaEnabled(boolean value) { alpacaEnabled = value; }
    public boolean isCacheEnabled() { return cacheEnabled; }
    public void setCacheEnabled(boolean value) { cacheEnabled = value; }
    public int getRequestsPerMinute() { return requestsPerMinute; }
    public void setRequestsPerMinute(int value) {
        if (value < 1 || value > 120) throw new IllegalArgumentException("News request limit must be 1–120");
        requestsPerMinute = value;
    }
}
