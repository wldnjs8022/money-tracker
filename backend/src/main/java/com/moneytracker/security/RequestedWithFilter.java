package com.moneytracker.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CSRF guard for the cookie session: a state-changing request must carry
 * `X-Requested-With: XMLHttpRequest`. A page on another site can't add that header without a CORS
 * preflight, which this server never approves (and the cookie is SameSite=Lax on top). It applies
 * to every path, not just /api: the server has no other unsafe endpoints, and matching on the path
 * would let an encoded one (/%61pi/...) slip past.
 */
public class RequestedWithFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return SAFE.contains(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        if (!"XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            SecurityConfig.writeError(response, HttpServletResponse.SC_FORBIDDEN, "잘못된 요청이에요. 페이지를 새로고침해 주세요.");
            return;
        }
        chain.doFilter(request, response);
    }
}
