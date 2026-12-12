package com.smartparking.filter;

import com.smartparking.entity.StaffUser;
import com.smartparking.repository.StaffUserRepository;
import com.smartparking.service.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Filter that authenticates staff requests carrying an
 * {@code Authorization: Bearer <jwt>} header.
 *
 * <p>The token is validated (signature, expiration, issuer, audience) and the
 * staff user is loaded from the database so disabled accounts and stale roles
 * are honored. Roles are derived from the database record via the token's
 * subject claim linkage, never trusted from client input.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final StaffUserRepository staffUserRepository;

    public JwtAuthenticationFilter(JwtService jwtService, StaffUserRepository staffUserRepository) {
        this.jwtService = jwtService;
        this.staffUserRepository = staffUserRepository;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        try {
            Claims claims = jwtService.parseToken(token);
            String username = claims.getSubject();

            Optional<StaffUser> userOpt = staffUserRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                log.warn("JWT presented for unknown staff user: {}", username);
                sendUnauthorized(response, "Unknown staff user");
                return;
            }

            StaffUser user = userOpt.get();
            if (Boolean.FALSE.equals(user.getEnabled())) {
                log.warn("JWT presented for disabled staff user: {}", username);
                sendUnauthorized(response, "Account is disabled");
                return;
            }

            String role = user.getRole() != null
                    ? user.getRole().toUpperCase(Locale.ROOT)
                    : "";

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            user,
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + role)));

            SecurityContextHolder.getContext().setAuthentication(authentication);

        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Rejected JWT: {}", e.getMessage());
            sendUnauthorized(response, "Invalid or expired token");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void sendUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"success\":false,\"message\":\"" + message + "\"}");
    }
}
