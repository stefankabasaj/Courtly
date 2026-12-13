package com.stefankabasaj.courtly.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class JwtService {

    private static final String CLAIM_USER_ID = "userId";
    private static final String CLAIM_ROLE = "role";

    private final SecretKey secretKey;
    private final JwtParser parser;
    private final long expirationMs;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms}") long expirationMs
    ) {
        if (expirationMs < 1_000) {
            throw new IllegalArgumentException("JWT lifetime must be at least one second");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.parser = Jwts.parser().verifyWith(secretKey).build();
        this.expirationMs = expirationMs;
    }

    public IssuedToken issueToken(UUID userId, String email, String role) {
        Instant now = Instant.now();
        Instant expiry = now.plusMillis(expirationMs);

        String token = Jwts.builder()
                .subject(email)
                .claim(CLAIM_USER_ID, userId.toString())
                .claim(CLAIM_ROLE, role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(secretKey)
                .compact();

        // Match the token's whole-second expiration timestamp.
        return new IssuedToken(token, Instant.ofEpochSecond(expiry.getEpochSecond()));
    }

    /**
     * Verifies a signed token and returns its authenticated principal.
     * Invalid, expired or incomplete tokens return an empty result.
     */
    public Optional<AuthenticatedUser> parseToken(String token) {
        try {
            Claims claims = parser.parseSignedClaims(token)
                    .getPayload();

            String userId = claims.get(CLAIM_USER_ID, String.class);
            String role = claims.get(CLAIM_ROLE, String.class);
            if (userId == null || claims.getSubject() == null || claims.getSubject().isBlank()
                    || claims.getExpiration() == null || !("USER".equals(role) || "ADMIN".equals(role))) {
                log.warn("JWT rejected: missing or invalid required claims");
                return Optional.empty();
            }

            return Optional.of(new AuthenticatedUser(
                    UUID.fromString(userId), claims.getSubject(), role));
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("JWT rejected: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
