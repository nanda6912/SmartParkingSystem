package com.smartparking.service;

import com.smartparking.entity.StaffUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

/**
 * Service for generating and validating signed JWT access tokens for staff users.
 * Tokens are HS256-signed using a secret supplied via environment variable.
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final SecretKey signingKey;
    private final long accessTokenExpirationMs;
    private final String issuer;
    private final String audience;

    public JwtService(
            @Value("${jwt.secret:}") String secret,
            @Value("${jwt.access-token-expiration-ms:900000}") long accessTokenExpirationMs,
            @Value("${jwt.issuer:smart-parking-system}") String issuer,
            @Value("${jwt.audience:smart-parking-staff}") String audience) {

        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT secret is not configured. Set the JWT_SECRET environment variable.");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "JWT secret must be at least 32 bytes (256 bits) for HS256 signing.");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.accessTokenExpirationMs = accessTokenExpirationMs;
        this.issuer = issuer;
        this.audience = audience;
    }

    /**
     * Generates a signed JWT access token for the given staff user.
     */
    public String generateToken(StaffUser user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.getUsername())
                .claim("role", user.getRole() != null ? user.getRole().toUpperCase() : "")
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessTokenExpirationMs)))
                .signWith(signingKey)
                .compact();
    }

    /**
     * Validates the token signature, expiration, issuer and audience.
     *
     * @return the token claims if valid
     * @throws JwtException if the token is malformed, expired, tampered or
     *                     incorrectly signed
     */
    public Claims parseToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(issuer)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            if (claims.getAudience() == null || !claims.getAudience().contains(audience)) {
                log.warn("JWT validation failed: Invalid audience");
                throw new JwtException("Invalid token audience");
            }
            return claims;
        } catch (ExpiredJwtException e) {
            log.warn("JWT validation failed: Token expired");
            throw e;
        } catch (SignatureException e) {
            log.warn("JWT validation failed: Invalid signature");
            throw e;
        } catch (MalformedJwtException e) {
            log.warn("JWT validation failed: Malformed token");
            throw e;
        } catch (JwtException e) {
            // Check for issuer mismatch
            if (e.getMessage() != null && e.getMessage().contains("issuer")) {
                log.warn("JWT validation failed: Incorrect issuer");
            } else {
                log.warn("JWT validation failed: {}", e.getMessage());
            }
            throw e;
        } catch (IllegalArgumentException e) {
            log.warn("JWT validation failed: Invalid argument - {}", e.getMessage());
            throw e;
        }
    }

    /**
     * Extracts the username (subject) from a valid token.
     */
    public Optional<String> extractUsername(String token) {
        try {
            return Optional.ofNullable(parseToken(token).getSubject());
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
