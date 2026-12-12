package com.smartparking.service;

import com.smartparking.entity.StaffUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-jwt-secret-key-32bytes!!";
    private static final String OTHER_SECRET = "different-unit-test-secret-32byt";

    private JwtService jwtService;
    private StaffUser user;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(SECRET, 900000, "test-issuer", "test-audience");

        user = new StaffUser();
        user.setId(1L);
        user.setUsername("testadmin");
        user.setRole("admin");
        user.setEnabled(true);
    }

    @Test
    void shouldGenerateAndParseValidToken() {
        String token = jwtService.generateToken(user);

        Claims claims = jwtService.parseToken(token);

        assertThat(claims.getSubject()).isEqualTo("testadmin");
        assertThat(claims.get("role", String.class)).isEqualTo("ADMIN");
        assertThat(claims.getIssuer()).isEqualTo("test-issuer");
        assertThat(claims.getAudience()).contains("test-audience");
        assertThat(claims.getExpiration()).isAfter(new Date());
    }

    @Test
    void shouldRejectTamperedToken() {
        String token = jwtService.generateToken(user);
        String tampered = token.substring(0, token.lastIndexOf('.') + 5) + "XX" + token.substring(token.lastIndexOf('.') + 7);

        assertThatThrownBy(() -> jwtService.parseToken(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectTokenSignedWithDifferentKey() {
        SecretKey otherKey = Keys.hmacShaKeyFor(OTHER_SECRET.getBytes(StandardCharsets.UTF_8));
        String foreign = Jwts.builder()
                .subject("testadmin")
                .issuer("test-issuer")
                .audience().add("test-audience").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900000))
                .signWith(otherKey)
                .compact();

        assertThatThrownBy(() -> jwtService.parseToken(foreign))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectExpiredToken() {
        JwtService shortLived = new JwtService(SECRET, -1000, "test-issuer", "test-audience");
        String token = shortLived.generateToken(user);

        assertThatThrownBy(() -> jwtService.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectTokenWithWrongIssuer() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .subject("testadmin")
                .issuer("evil-issuer")
                .audience().add("test-audience").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900000))
                .signWith(key)
                .compact();

        assertThatThrownBy(() -> jwtService.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectTokenWithWrongAudience() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .subject("testadmin")
                .issuer("test-issuer")
                .audience().add("wrong-audience").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 900000))
                .signWith(key)
                .compact();

        assertThatThrownBy(() -> jwtService.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectMalformedToken() {
        assertThatThrownBy(() -> jwtService.parseToken("not.a.jwt"))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtService.parseToken(""))
                .isInstanceOf(Exception.class);
    }

    @Test
    void shouldFailFast_WhenSecretMissing() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new JwtService("", 900000, "i", "a"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldFailFast_WhenSecretTooShort() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new JwtService("short", 900000, "i", "a"))
                .isInstanceOf(IllegalStateException.class);
    }
}
