package com.ragsystem.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ragsystem.config.RagProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Per-client token buckets (in memory: this app runs as one instance). */
@Component
public class RateLimiter {

    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(25)).maximumSize(100_000).build();
    private final RagProperties.Limits limits;

    public RateLimiter(RagProperties props) {
        this.limits = props.limits();
    }

    /** @return seconds to wait, or 0 if allowed */
    public long tryAsk(String client) {
        Bucket b = buckets.get(client, k -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(limits.asksPerMinute()).refillGreedy(limits.asksPerMinute(), Duration.ofMinutes(1)).build())
                .addLimit(Bandwidth.builder().capacity(limits.asksPerDay()).refillIntervally(limits.asksPerDay(), Duration.ofDays(1)).build())
                .build());
        ConsumptionProbe p = b.tryConsumeAndReturnRemaining(1);
        return p.isConsumed() ? 0 : Math.max(1, Duration.ofNanos(p.getNanosToWaitForRefill()).toSeconds());
    }
}
