package com.moneytracker.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** `app.*` settings from application.yml (secrets come from the environment or backend/.env). */
@ConfigurationProperties("app")
public record AppProperties(Jwt jwt, Cookie cookie, Ai ai, RateLimit rateLimit, boolean seed) {

    public record Jwt(String secret, Duration ttl, Duration refreshAfter) {}

    public record Cookie(String name, boolean secure) {}

    /**
     * Per-address and per-user limits on sign-in, sign-up, guest sessions and AI quick entry
     * (RateLimitFilter). Turned off, only the server's daily AI budget is left.
     */
    public record RateLimit(boolean enabled) {}

    /**
     * `dailyLimit`: AI quick-entry calls a day for the whole server, whoever makes them; 0 allows
     * none. It holds even with the rate limits off (RateLimitFilter).
     */
    public record Ai(String apiKey, String authToken, String model, int dailyLimit) {

        /** True when the server has credentials for the Claude API. The key never reaches the browser. */
        public boolean configured() {
            return (apiKey != null && !apiKey.isBlank()) || (authToken != null && !authToken.isBlank());
        }
    }
}
