package com.moneytracker.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class RateLimitFilterTest {

    /** A clock the test moves by hand. */
    static class TestClock extends Clock {
        Instant now = Instant.parse("2026-11-22T03:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    final TestClock clock = new TestClock();
    final RateLimiter limiter = new RateLimiter(clock);
    final RateLimitFilter filter = new RateLimitFilter(limiter, 500, true);

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    MockHttpServletResponse send(String uri, String address) throws Exception {
        return send(filter, uri, address);
    }

    static MockHttpServletResponse send(RateLimitFilter through, String uri, String address) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRemoteAddr(address);
        MockHttpServletResponse response = new MockHttpServletResponse();
        through.doFilter(request, response, new MockFilterChain());
        return response;
    }

    void signIn(String userId) {
        var auth = UsernamePasswordAuthenticationToken.authenticated(new AuthUser(userId, true), null, List.of());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void fiveSignInsAMinutePerAddress() throws Exception {
        for (int i = 0; i < 5; i++) assertThat(send("/api/auth/login", "1.1.1.1").getStatus()).isEqualTo(200);
        MockHttpServletResponse blocked = send("/api/auth/login", "1.1.1.1");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("60");
        assertThat(blocked.getContentAsString()).contains(RateLimitFilter.SOON);

        assertThat(send("/api/auth/login", "2.2.2.2").getStatus()).isEqualTo(200);
        assertThat(send("/api/auth/signup", "1.1.1.1").getStatus()).isEqualTo(200);
        // An encoded path is the same endpoint to Spring, so it counts too.
        assertThat(send("/%61pi/auth/login", "1.1.1.1").getStatus()).isEqualTo(429);

        clock.now = clock.now.plusSeconds(45);
        assertThat(send("/api/auth/login", "1.1.1.1").getHeader("Retry-After")).isEqualTo("15");
        clock.now = clock.now.plus(Duration.ofSeconds(15));
        assertThat(send("/api/auth/login", "1.1.1.1").getStatus()).isEqualTo(200);
    }

    @Test
    void guestsHaveADailyCapOnTopOfTheMinuteOne() throws Exception {
        for (int i = 0; i < 50; i++) {
            if (i % 10 == 0) clock.now = clock.now.plusSeconds(61);
            assertThat(send("/api/auth/guest", "3.3.3.3").getStatus()).as("guest %d", i).isEqualTo(200);
        }
        clock.now = clock.now.plusSeconds(61);
        MockHttpServletResponse full = send("/api/auth/guest", "3.3.3.3");
        assertThat(full.getStatus()).isEqualTo(429);
        assertThat(full.getContentAsString()).contains("시간 뒤에 다시 해 주세요.");
        clock.now = clock.now.plus(Duration.ofDays(1));
        assertThat(send("/api/auth/guest", "3.3.3.3").getStatus()).isEqualTo(200);
    }

    @Test
    void aRefusedBurstDoesNotUseUpTheDay() throws Exception {
        for (int i = 0; i < 10; i++) assertThat(send("/api/auth/guest", "5.5.5.5").getStatus()).isEqualTo(200);
        for (int i = 0; i < 50; i++) assertThat(send("/api/auth/guest", "5.5.5.5").getStatus()).isEqualTo(429);
        clock.now = clock.now.plusSeconds(61);
        assertThat(send("/api/auth/guest", "5.5.5.5").getStatus()).isEqualTo(200);
    }

    @Test
    void anIpv6ClientCountsByItsSlash64() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(send("/api/auth/login", "2001:db8:1234:5678:0:0:0:" + (i + 1)).getStatus()).isEqualTo(200);
        }
        assertThat(send("/api/auth/login", "2001:db8:1234:5678:ffff:1:2:3").getStatus()).isEqualTo(429);
        assertThat(send("/api/auth/login", "2001:db8:1234:5679:0:0:0:1").getStatus()).isEqualTo(200);
        // An IPv4 client that reaches the server as an IPv4-mapped IPv6 address is the same client.
        for (int i = 0; i < 5; i++) assertThat(send("/api/auth/signup", "6.6.6.6").getStatus()).isEqualTo(200);
        assertThat(send("/api/auth/signup", "0:0:0:0:0:ffff:606:606").getStatus()).isEqualTo(429);
    }

    @Test
    void aiQuickEntryCountsSignedInRequestsPerAddressAndPerUser() throws Exception {
        // Not signed in: refused further on, so never counted.
        for (int i = 0; i < 30; i++) assertThat(send("/api/ai/parse", "7.7.7.7").getStatus()).isEqualTo(200);

        signIn("user-a");
        for (int i = 0; i < 20; i++) assertThat(send("/api/ai/parse", "7.7.7.7").getStatus()).isEqualTo(200);
        assertThat(send("/api/ai/parse", "7.7.7.7").getStatus()).isEqualTo(429);
        // The same user from another address is still over their own limit...
        assertThat(send("/api/ai/parse", "8.8.8.8").getStatus()).isEqualTo(429);
        // ...and another user on the first address is over that address's limit.
        signIn("user-b");
        assertThat(send("/api/ai/parse", "7.7.7.7").getStatus()).isEqualTo(429);
        assertThat(send("/api/ai/parse", "9.9.9.9").getStatus()).isEqualTo(200);
    }

    @Test
    void aiQuickEntryHasOneDailyBudgetForTheWholeServer() throws Exception {
        RateLimitFilter small = new RateLimitFilter(limiter, 3, true);
        for (int i = 0; i < 3; i++) {
            signIn("user-" + i);
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ai/parse");
            request.setRemoteAddr("10.1.0." + i);
            MockHttpServletResponse response = new MockHttpServletResponse();
            small.doFilter(request, response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(200);
        }
        signIn("someone-new");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ai/parse");
        request.setRemoteAddr("10.1.0.99");
        MockHttpServletResponse spent = new MockHttpServletResponse();
        small.doFilter(request, spent, new MockFilterChain());
        assertThat(spent.getStatus()).isEqualTo(429);
        assertThat(spent.getContentAsString()).contains(RateLimitFilter.AI_SPENT);
    }

    @Test
    void withTheLimitsOffOnlyTheAiBudgetIsLeft() throws Exception {
        RateLimitFilter off = new RateLimitFilter(limiter, 25, false);
        for (int i = 0; i < 30; i++) {
            assertThat(send(off, "/api/auth/login", "1.1.1.1").getStatus()).isEqualTo(200);
            assertThat(send(off, "/api/auth/guest", "1.1.1.1").getStatus()).isEqualTo(200);
            // Not signed in: refused further on, so it never uses up the budget.
            assertThat(send(off, "/api/ai/parse", "1.1.1.1").getStatus()).isEqualTo(200);
        }
        // One user past the per-user minute limit (20): only the server's budget counts now.
        signIn("user-a");
        for (int i = 0; i < 25; i++) assertThat(send(off, "/api/ai/parse", "1.1.1.1").getStatus()).isEqualTo(200);
        MockHttpServletResponse spent = send(off, "/api/ai/parse", "2.2.2.2");
        assertThat(spent.getStatus()).isEqualTo(429);
        assertThat(spent.getContentAsString()).contains(RateLimitFilter.AI_SPENT);
        assertThat(spent.getHeader("Retry-After")).isEqualTo("86400");
    }

    @Test
    void aZeroBudgetAllowsNoAiCall() throws Exception {
        RateLimitFilter none = new RateLimitFilter(limiter, 0, true);
        signIn("user-a");
        MockHttpServletResponse refused = send(none, "/api/ai/parse", "1.1.1.1");
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getContentAsString()).contains(RateLimitFilter.AI_SPENT);
        // Nothing was counted toward the client's own windows either.
        RateLimitFilter some = new RateLimitFilter(limiter, 500, true);
        for (int i = 0; i < 20; i++) assertThat(send(some, "/api/ai/parse", "1.1.1.1").getStatus()).isEqualTo(200);
    }

    @Test
    void anAddressThatIsNotSpelledLikeOneIsKeptAsItIs() {
        for (String odd : new String[] {"zz:1", "foo *", "evil.example:80", "1.2.3.4:5", "\u0663:1", ".:1", ".1:2"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
            request.setRemoteAddr(odd);
            assertThat(RateLimitFilter.client(request)).isEqualTo(odd);
        }
    }

    @Test
    void parallelRequestsCannotSlipPastAFullWindow() throws Exception {
        int threads = 64;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(16);
        var start = new java.util.concurrent.CountDownLatch(1);
        var passed = new java.util.concurrent.atomic.AtomicInteger();
        var done = new java.util.ArrayList<java.util.concurrent.Future<?>>();
        for (int i = 0; i < threads; i++) {
            done.add(pool.submit(() -> {
                start.await();
                if (limiter.hit(List.of(new RateLimiter.Bucket("burst", 5, Duration.ofMinutes(1)))) == null) passed.incrementAndGet();
                return null;
            }));
        }
        start.countDown();
        for (var f : done) f.get();
        pool.shutdown();
        assertThat(passed.get()).isEqualTo(5);
    }

    @Test
    void everythingElseIsLeftAlone() throws Exception {
        for (int i = 0; i < 30; i++) {
            MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/auth/me");
            get.setRemoteAddr("4.4.4.4");
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(get, response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(send("/api/transactions", "4.4.4.4").getStatus()).isEqualTo(200);
        }
    }

    @Test
    void tellsRoughlyHowLongToWait() {
        assertThat(RateLimitFilter.message(60)).isEqualTo(RateLimitFilter.SOON);
        assertThat(RateLimitFilter.message(121)).isEqualTo("요청이 너무 많아요. 3분 뒤에 다시 해 주세요.");
        assertThat(RateLimitFilter.message(86_000)).isEqualTo("요청이 너무 많아요. 24시간 뒤에 다시 해 주세요.");
    }

    @Test
    void theMapStaysBoundedButKeepsServerWideWindows() {
        RateLimiter.Bucket everyone = new RateLimiter.Bucket("budget", 1, Duration.ofDays(1), true);
        assertThat(limiter.hit(List.of(everyone))).isNull();
        // A client key can't pass for a server-wide one, whatever the client's address says.
        RateLimiter.Bucket spoofed = new RateLimiter.Bucket("signup-day foo *", 1, Duration.ofDays(1));
        assertThat(limiter.hit(List.of(spoofed))).isNull();
        RateLimiter.Bucket sameName = new RateLimiter.Bucket("budget", 1, Duration.ofDays(1));
        assertThat(limiter.hit(List.of(sameName))).isNull();
        for (int i = 0; i <= RateLimiter.MAX_KEYS; i++) {
            limiter.hit(List.of(new RateLimiter.Bucket("k" + i, 5, Duration.ofDays(1))));
        }
        clock.now = clock.now.plusSeconds(2);
        limiter.hit(List.of(new RateLimiter.Bucket("one more", 5, Duration.ofDays(1))));
        assertThat(limiter.size()).isLessThan(RateLimiter.PRUNE_ABOVE);
        // The per-client windows went; the server-wide one is still full.
        assertThat(limiter.hit(List.of(everyone))).isNotNull();
        assertThat(limiter.hit(List.of(spoofed))).isNull();
        assertThat(limiter.hit(List.of(sameName))).isNull();
    }
}
