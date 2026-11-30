package com.moneytracker.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Throttles the endpoints anyone can call without an account (sign-in, sign-up, guest sessions)
 * and the one that spends the server's Claude credits. Past a limit the request gets 429 with
 * Retry-After. It runs after the header check and the session cookie, so a refused cross-site
 * request never counts and AI quick entry is counted per user as well as per address, with one
 * daily budget for the whole server on top (AI_DAILY_LIMIT), since guests cost nothing to make.
 * With the per-client limits off (RATE_LIMIT=false) that budget is all that is left.
 *
 * The address is the TCP peer (or, with FORWARD_HEADERS=native behind a proxy, the client the
 * proxy names); an IPv6 client counts by its /64, since one host usually holds a whole /64.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    static final String SOON = "요청이 너무 많아요. 잠시 후 다시 해 주세요.";
    static final String AI_SPENT = "오늘 쓸 수 있는 AI 정리를 다 썼어요. 직접 입력해 주세요.";
    static final int DEFAULT_AI_PER_DAY = 500;

    /** Whom a limit counts: the client's address, the signed-in user, or everyone together. */
    enum Per { ADDRESS, USER, EVERYONE }

    record Limit(String name, Per per, int max, Duration window) {}

    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration DAY = Duration.ofDays(1);

    static final String AI_PARSE = "/api/ai/parse";
    static final String AI_ALL = "ai-all";

    /**
     * The limits per path. AI quick entry also has a server-wide daily budget, which is kept when the
     * per-client limits are off.
     */
    static Map<String, List<Limit>> limits(int aiPerDay, boolean perClient) {
        Limit budget = new Limit(AI_ALL, Per.EVERYONE, aiPerDay, DAY);
        if (!perClient) return Map.of(AI_PARSE, List.of(budget));
        return Map.of(
            "/api/auth/login", List.of(new Limit("login", Per.ADDRESS, 5, MINUTE)),
            // A new account or guest is a user row plus its default wallets, categories and keywords.
            "/api/auth/signup", List.of(new Limit("signup", Per.ADDRESS, 5, MINUTE), new Limit("signup-day", Per.ADDRESS, 30, DAY)),
            "/api/auth/guest", List.of(new Limit("guest", Per.ADDRESS, 10, MINUTE), new Limit("guest-day", Per.ADDRESS, 50, DAY)),
            AI_PARSE, List.of(
                new Limit("ai", Per.ADDRESS, 20, MINUTE), new Limit("ai-day", Per.ADDRESS, 300, DAY),
                new Limit("ai-user", Per.USER, 20, MINUTE), new Limit("ai-user-day", Per.USER, 300, DAY),
                budget));
    }

    private final RateLimiter limiter;
    private final Map<String, List<Limit>> limits;

    /** `perClient` false (RATE_LIMIT=false) leaves only the server's AI budget. */
    public RateLimitFilter(RateLimiter limiter, int aiPerDay, boolean perClient) {
        this.limiter = limiter;
        this.limits = limits(aiPerDay, perClient);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !limits.containsKey(ApiPaths.path(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        String path = ApiPaths.path(request);
        String user = signedInUser();
        // AI quick entry only counts signed-in requests: anything else is refused further on, before the AI.
        if (user == null && path.equals(AI_PARSE)) {
            chain.doFilter(request, response);
            return;
        }
        String address = client(request);
        List<RateLimiter.Bucket> buckets = limits.get(path).stream()
            .map(l -> switch (l.per()) {
                case ADDRESS -> new RateLimiter.Bucket(l.name() + " " + address, l.max(), l.window());
                case USER -> new RateLimiter.Bucket(l.name() + " " + user, l.max(), l.window());
                case EVERYONE -> new RateLimiter.Bucket(l.name(), l.max(), l.window(), true);
            })
            .toList();
        RateLimiter.Refusal refusal = limiter.hit(buckets);
        if (refusal != null) {
            response.setHeader("Retry-After", Long.toString(refusal.waitSeconds()));
            boolean budget = refusal.bucket().shared() && refusal.bucket().key().equals(AI_ALL);
            SecurityConfig.writeError(response, 429, budget ? AI_SPENT : message(refusal.waitSeconds()));
            return;
        }
        chain.doFilter(request, response);
    }

    /** What the user sees: soon, or roughly how long once a day window is full. */
    static String message(long waitSeconds) {
        if (waitSeconds <= 120) return SOON;
        if (waitSeconds < 3600) return "요청이 너무 많아요. " + (waitSeconds + 59) / 60 + "분 뒤에 다시 해 주세요.";
        return "요청이 너무 많아요. " + (waitSeconds + 3599) / 3600 + "시간 뒤에 다시 해 주세요.";
    }

    private static String signedInUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthUser user ? user.id() : null;
    }

    /**
     * An IPv4 address as it is, an IPv6 address by its /64. Anything that isn't spelled like an
     * address (an X-Forwarded-For value a misconfigured proxy passed on) is kept as it is and never
     * resolved, so it can't cost a DNS lookup: InetAddress only reads a value as a literal when it
     * starts with a hex digit or ':', and looks anything else up.
     */
    static String client(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        if (address == null || address.indexOf(':') < 0) return address;
        for (int i = 0; i < address.length(); i++) {
            char c = address.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex && c != ':' && (c != '.' || i == 0)) return address;
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            if (parsed instanceof Inet4Address) return parsed.getHostAddress(); // ::ffff:a.b.c.d
            return HexFormat.of().formatHex(parsed.getAddress(), 0, 8) + "::/64";
        } catch (UnknownHostException e) {
            return address;
        }
    }
}
