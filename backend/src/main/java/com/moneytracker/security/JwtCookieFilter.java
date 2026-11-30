package com.moneytracker.security;

import com.moneytracker.entity.User;
import com.moneytracker.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads the session cookie on API requests. A valid token for a user that still exists, carrying
 * that user's current session version, signs the request in. A stale one (expired, forged, signed
 * out, a guest that became a member or was merged away) signs nobody in.
 *
 * Answers reach a browser in any order, so a 401 never clears the cookie: it could be the one another
 * tab's sign-in has just set. A stale cookie stays until the next sign-in replaces it. Only reads renew
 * a session: a save may have waited for the login that moved its guest away.
 */
public class JwtCookieFilter extends OncePerRequestFilter {

    private final JwtService jwt;
    private final SessionCookie cookies;
    private final UserRepository users;

    public JwtCookieFilter(JwtService jwt, SessionCookie cookies, UserRepository users) {
        this.jwt = jwt;
        this.cookies = cookies;
        this.users = users;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !ApiPaths.isApi(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        Optional<String> token = cookies.read(request);
        if (token.isPresent()) {
            Optional<JwtService.Session> session = jwt.read(token.get());
            Optional<User> user = session.flatMap(s -> users.findById(s.userId())
                .filter(u -> u.getSessionVersion() == s.version()));
            if (user.isPresent()) {
                AuthUser principal = new AuthUser(user.get().getId(), user.get().isGuest());
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
                SecurityContextHolder.setContext(context);
                if ("GET".equals(request.getMethod()) && jwt.shouldRefresh(session.get())) {
                    cookies.write(response, jwt.issue(user.get()));
                }
            }
        }
        chain.doFilter(request, response);
    }
}
