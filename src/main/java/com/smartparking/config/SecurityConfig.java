package com.smartparking.config;

import com.smartparking.filter.JwtAuthenticationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless Spring Security configuration for staff JWT Bearer authentication.
 *
 * <p>Only staff-facing endpoints require authentication. Customer-facing
 * endpoints (parking slot availability, booking, receipts, health checks)
 * remain publicly accessible exactly as before.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    /**
     * The filter must run only inside the Spring Security chain. Disable the
     * servlet container's automatic registration of the @Component filter.
     */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // --- Public: static frontend pages ---
                // exit.html is served publicly because browser page navigations
                // cannot carry the Authorization Bearer header. The page shell
                // contains no sensitive data; all staff data endpoints below
                // remain protected, and exit.html performs its own client-side
                // auth check via /api/auth/me before rendering.
                .requestMatchers(
                        "/", "/index.html", "/login.html", "/exit.html",
                        "/ground-floor.html", "/floor1.html",
                        "/favicon.ico", "/styles/**", "/js/**",
                        "/*.css", "/*.js", "/*.ico", "/*.png", "/*.jpg", "/*.svg",
                        "/error")
                    .permitAll()
                // --- Public: customer-facing APIs (unchanged behavior) ---
                .requestMatchers("/api/auth/login").permitAll()
                .requestMatchers("/api/parking-slots/**").permitAll()
                .requestMatchers("/api/health/**").permitAll()
                .requestMatchers("/health", "/health/**").permitAll()
                .requestMatchers("/receipt/**").permitAll()
                // --- Public: docs / actuator health ---
                .requestMatchers("/v3/api-docs", "/v3/api-docs/**",
                        "/swagger-ui.html", "/swagger-ui/**").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                // --- Staff-only: exit management, sync, auth session APIs ---
                .requestMatchers("/api/exit/**", "/api/sync/**",
                        "/api/auth/me", "/api/auth/logout",
                        "/api/auth/change-password")
                    .hasAnyRole("ADMIN", "STAFF")
                // Everything else keeps its previous (public) behavior
                .anyRequest().permitAll())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(this::handleUnauthorized)
                .accessDeniedHandler(this::handleForbidden))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private void handleUnauthorized(HttpServletRequest request, HttpServletResponse response,
                                     Exception authException) throws java.io.IOException {
        if (isBrowserPageRequest(request)) {
            response.sendRedirect("/login.html");
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"success\":false,\"message\":\"Authentication required\"}");
    }

    private void handleForbidden(HttpServletRequest request, HttpServletResponse response,
                                 Exception accessDeniedException) throws java.io.IOException {
        if (isBrowserPageRequest(request)) {
            response.sendRedirect("/login.html");
            return;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"success\":false,\"message\":\"Access denied\"}");
    }

    private boolean isBrowserPageRequest(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        String uri = request.getRequestURI();
        return (accept != null && accept.contains("text/html"))
                || uri.endsWith(".html");
    }
}
