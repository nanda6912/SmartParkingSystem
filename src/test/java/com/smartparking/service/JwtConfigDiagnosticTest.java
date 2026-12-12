package com.smartparking.service;

import com.smartparking.entity.StaffUser;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies JwtService token generation and validation categories
 * (signature, issuer, audience, expiration) without requiring
 * environment-specific configuration or a database.
 */
class JwtConfigDiagnosticTest {

    private static final String TEST_SECRET =
            "diagnostic-test-secret-key-with-32-plus-bytes!!";

    private JwtService newJwtService() {
        return new JwtService(TEST_SECRET, 900000L,
                "smart-parking-system", "smart-parking-staff");
    }

    private StaffUser testUser() {
        StaffUser user = new StaffUser();
        user.setId(1L);
        user.setUsername("testuser");
        user.setRole("admin");
        user.setEnabled(true);
        return user;
    }

    @Test
    void shouldGenerateAndValidateToken() {
        JwtService jwtService = newJwtService();
        String token = jwtService.generateToken(testUser());

        assertThat(token).isNotNull().isNotEmpty();

        Claims claims = jwtService.parseToken(token);
        assertThat(claims.getSubject()).isEqualTo("testuser");
        assertThat(claims.getIssuer()).isEqualTo("smart-parking-system");
        assertThat(claims.getAudience()).contains("smart-parking-staff");
    }

    @Test
    void shouldRejectTokenSignedWithDifferentSecret() {
        JwtService issuer = newJwtService();
        JwtService other = new JwtService(
                "a-completely-different-secret-key-32bytes!!!",
                900000L, "smart-parking-system", "smart-parking-staff");

        String token = issuer.generateToken(testUser());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> other.parseToken(token))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void shouldRejectExpiredToken() {
        JwtService jwtService = new JwtService(TEST_SECRET, -1000L,
                "smart-parking-system", "smart-parking-staff");
        String token = jwtService.generateToken(testUser());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jwtService.parseToken(token))
                .isInstanceOf(io.jsonwebtoken.ExpiredJwtException.class);
    }

    @Test
    void shouldRejectIncorrectIssuer() {
        JwtService issuer = new JwtService(TEST_SECRET, 900000L,
                "wrong-issuer", "smart-parking-staff");
        JwtService validator = newJwtService();

        String token = issuer.generateToken(testUser());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> validator.parseToken(token))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void shouldRejectBlankSecret() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new JwtService("", 900000L, "iss", "aud"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT secret is not configured");
    }

    @Test
    void shouldRejectShortSecret() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new JwtService("short", 900000L, "iss", "aud"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }
}
