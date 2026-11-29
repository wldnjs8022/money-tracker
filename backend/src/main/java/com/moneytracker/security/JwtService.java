package com.moneytracker.security;

import com.moneytracker.config.AppProperties;
import com.moneytracker.entity.User;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Signs and checks the session token (HS256 JWT: subject = user id, issued-at, expiry, and the
 * user's session version, which sign-out bumps so every earlier token stops working).
 */
@Component
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final String VERSION = "sv";

    public record Session(String userId, int version, Instant issuedAt) {}

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Duration ttl;
    private final Duration refreshAfter;
    private final Clock clock;

    public JwtService(AppProperties props, Clock clock) {
        SecretKey key = new SecretKeySpec(secret(props.jwt().secret()), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.ttl = props.jwt().ttl();
        this.refreshAfter = props.jwt().refreshAfter();
        this.clock = clock;
    }

    /** At least 256 bits. Base64 text is decoded; anything else is used as UTF-8. */
    private static byte[] secret(String configured) {
        if (configured == null || configured.isBlank()) {
            log.warn("JWT_SECRET is not set: using a random key, so sessions end when the server restarts.");
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            return random;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException notBase64) {
            bytes = configured.getBytes(StandardCharsets.UTF_8);
        }
        if (bytes.length < 32) throw new IllegalStateException("JWT_SECRET must be at least 32 bytes (openssl rand -base64 32).");
        return bytes;
    }

    public String issue(User user) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .subject(user.getId())
            .issuedAt(now)
            .expiresAt(now.plus(ttl))
            .claim(VERSION, user.getSessionVersion())
            .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /** The session a token carries, or empty when it is forged, malformed, expired or has no version. */
    public Optional<Session> read(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (jwt.getSubject() == null || !(jwt.getClaims().get(VERSION) instanceof Number version)) return Optional.empty();
            return Optional.of(new Session(jwt.getSubject(), version.intValue(), jwt.getIssuedAt()));
        } catch (JwtException e) {
            return Optional.empty();
        }
    }

    /** Sliding expiry: a token older than refreshAfter gets replaced on its next GET. */
    public boolean shouldRefresh(Session session) {
        return session.issuedAt() == null || session.issuedAt().plus(refreshAfter).isBefore(clock.instant());
    }

    public Duration ttl() {
        return ttl;
    }
}
