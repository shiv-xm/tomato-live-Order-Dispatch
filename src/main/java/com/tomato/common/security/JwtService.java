package com.tomato.common.security;

import com.tomato.config.TomatoProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey signingKey;
    private final long expirationSeconds;

    public JwtService(TomatoProperties properties) {
        String secret = properties.jwt() != null ? properties.jwt().secret() : null;
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET must be configured and at least 32 bytes long"
            );
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationSeconds = properties.jwt().expirationSeconds();
    }

    public String generateToken(UUID userId, String email, UserRole role, UUID actorId) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(expirationSeconds);
        var builder = Jwts.builder()
                .subject(userId.toString())
                .claim("email", email)
                .claim("role", role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry));
        if (actorId != null) {
            builder.claim("actorId", actorId.toString());
        }
        return builder.signWith(signingKey).compact();
    }

    public AuthenticatedUser parseAndValidate(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        UUID userId = UUID.fromString(claims.getSubject());
        String email = claims.get("email", String.class);
        UserRole role = UserRole.valueOf(claims.get("role", String.class));
        String actorIdStr = claims.get("actorId", String.class);
        UUID actorId = (actorIdStr != null && !actorIdStr.isBlank()) ? UUID.fromString(actorIdStr) : null;
        return new AuthenticatedUser(userId, email, role, actorId);
    }

    public long getExpirationSeconds() {
        return expirationSeconds;
    }
}

