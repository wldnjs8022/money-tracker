package com.moneytracker.security;

import com.moneytracker.config.AppProperties;
import com.moneytracker.repository.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless API security: the session is a JWT in an HttpOnly cookie, read by JwtCookieFilter.
 * Everything under /api needs a signed-in user (member or guest) except the sign-in endpoints.
 */
@Configuration
@ConditionalOnWebApplication // the seed task runs without a web server
public class SecurityConfig {

    /** No username/password login through Spring Security itself (AuthService does it). */
    @Bean
    UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException(username);
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(
        HttpSecurity http, JwtService jwt, SessionCookie cookies, UserRepository users, AppProperties props, Clock clock)
        throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable) // replaced by RequestedWithFilter + SameSite=Lax
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/auth/guest", "/api/auth/signup", "/api/auth/login", "/api/auth/logout")
                .permitAll()
                .requestMatchers("/api/**").authenticated()
                .anyRequest().permitAll())
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> writeError(res, HttpServletResponse.SC_UNAUTHORIZED, "로그인이 필요해요."))
                .accessDeniedHandler((req, res, ex) -> writeError(res, HttpServletResponse.SC_FORBIDDEN, "권한이 없어요.")))
            .addFilterBefore(new RequestedWithFilter(), UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new JwtCookieFilter(jwt, cookies, users), UsernamePasswordAuthenticationFilter.class);
        // After both: a request refused for a missing header never counts, and the limits that are
        // per user can see who is signed in. RATE_LIMIT=false lifts the per-client limits only: the
        // server's daily AI budget stays, since it bounds what the Claude key can spend.
        boolean perClient = props.rateLimit() == null || props.rateLimit().enabled();
        int aiPerDay = props.ai() == null ? RateLimitFilter.DEFAULT_AI_PER_DAY : props.ai().dailyLimit();
        http.addFilterAfter(new RateLimitFilter(new RateLimiter(clock), aiPerDay, perClient), JwtCookieFilter.class);
        return http.build();
    }

    static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message.replace("\"", "\\\"") + "\"}");
    }
}
