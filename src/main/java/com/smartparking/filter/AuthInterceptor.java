package com.smartparking.filter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Interceptor to prevent caching of sensitive pages.
 * API authorization for /api/exit/** is enforced by Spring Security JWT
 * authentication (see SecurityConfig and JwtAuthenticationFilter).
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String uri = request.getRequestURI();

        // Disable caching for exit.html to prevent back-button access after logout
        if (uri.endsWith("/exit.html")) {
            response.setHeader("Cache-Control", "no-cache, no-store, must-revalidate");
            response.setHeader("Pragma", "no-cache");
            response.setDateHeader("Expires", 0);
        }

        return true;
    }
}
