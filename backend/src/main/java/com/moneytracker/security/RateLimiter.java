package com.moneytracker.security;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fixed-window hit counters kept in memory, which is enough for one server process. A request
 * passes only while every window it belongs to has room, and only a request that passes is
 * counted, so a burst the minute window refuses doesn't use up the day. Checking and counting
 * happen under one lock, so parallel requests can't slip past a full window. Windows that ended
 * are dropped as the map grows; past a hard cap the per-client ones go too (a flood from very many
 * addresses resets them instead of filling the heap). Shared windows (one for the whole server)
 * live in a map of their own, so no client key can pass for one and outlive a reset.
 */
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    /**
     * One window a request counts against: at most `max` hits per `window` for `key` (no hit at all
     * when `max` is 0 or less). A shared bucket is one window for the whole server.
     */
    public record Bucket(String key, int max, Duration window, boolean shared) {

        public Bucket(String key, int max, Duration window) {
            this(key, max, window, false);
        }
    }

    /** A refused request: which full window refused it, and the seconds until that window resets. */
    public record Refusal(Bucket bucket, long waitSeconds) {}

    static final int PRUNE_ABOVE = 10_000;
    static final int MAX_KEYS = 100_000;

    private record Window(long resetsAt, int hits) {}

    // Both maps are only touched under this object's lock.
    private final Map<String, Window> perClient = new HashMap<>();
    private final Map<String, Window> shared = new HashMap<>();
    private long lastPrune;
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts one hit in every bucket when all of them have room, and returns null. Otherwise counts
     * nothing and returns the full bucket whose window resets last.
     */
    public synchronized Refusal hit(List<Bucket> buckets) {
        long now = clock.millis();
        Refusal refusal = null;
        for (Bucket b : buckets) {
            Window w = windows(b).get(b.key());
            boolean open = w != null && now < w.resetsAt();
            if (open ? w.hits() >= b.max() : b.max() <= 0) {
                long resetsAt = open ? w.resetsAt() : now + b.window().toMillis();
                long wait = Math.max(1, (resetsAt - now + 999) / 1000);
                if (refusal == null || wait > refusal.waitSeconds()) refusal = new Refusal(b, wait);
            }
        }
        if (refusal != null) return refusal;
        for (Bucket b : buckets) {
            Map<String, Window> windows = windows(b);
            Window old = windows.get(b.key());
            windows.put(b.key(), old == null || now >= old.resetsAt()
                ? new Window(now + b.window().toMillis(), 1)
                : new Window(old.resetsAt(), old.hits() + 1));
        }
        prune(now);
        return null;
    }

    synchronized int size() {
        return perClient.size() + shared.size();
    }

    private Map<String, Window> windows(Bucket b) {
        return b.shared() ? shared : perClient;
    }

    private void prune(long now) {
        if (perClient.size() <= PRUNE_ABOVE || now - lastPrune < 1_000) return;
        lastPrune = now;
        perClient.values().removeIf(w -> now >= w.resetsAt());
        shared.values().removeIf(w -> now >= w.resetsAt());
        if (perClient.size() > MAX_KEYS) {
            log.warn("Rate limits reset: {} clients tracked at once, more than {}.", perClient.size(), MAX_KEYS);
            perClient.clear();
        }
    }
}
