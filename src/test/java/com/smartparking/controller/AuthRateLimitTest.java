package com.smartparking.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartparking.config.PasswordConfig;
import com.smartparking.config.SecurityConfig;
import com.smartparking.dto.LoginRequest;
import com.smartparking.entity.StaffUser;
import com.smartparking.filter.JwtAuthenticationFilter;
import com.smartparking.repository.StaffUserRepository;
import com.smartparking.service.AuthService;
import com.smartparking.service.JwtService;
import com.smartparking.service.ParkingService;
import com.smartparking.service.RateLimitingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Collections;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end rate limiting verification using the REAL RateLimitingService
 * and RateLimitingFilter (not mocked) with a small auth threshold.
 */
@WebMvcTest(controllers = {AuthController.class, ParkingController.class})
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class,
        AuthService.class, PasswordConfig.class, RateLimitingService.class})
@TestPropertySource(properties = {
        "jwt.secret=test-only-jwt-secret-key-for-unit-tests-32b",
        "jwt.access-token-expiration-ms=900000",
        "jwt.issuer=smart-parking-system-test",
        "jwt.audience=smart-parking-staff-test",
        "rate.limit.auth.requests=2",
        "rate.limit.general.requests=1000",
        "rate.limit.lock.requests=1000",
        "rate.limit.book.requests=1000",
        "rate.limit.view.requests=1000",
        "rate.limit.receipt.requests=1000"})
class AuthRateLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private StaffUserRepository staffUserRepository;

    @MockBean
    private ParkingService parkingService;

    private StaffUser testUser;

    @BeforeEach
    void setUp() {
        testUser = new StaffUser();
        testUser.setId(1L);
        testUser.setUsername("testadmin");
        testUser.setPassword(passwordEncoder.encode("Test@123"));
        testUser.setFullName("Test Admin");
        testUser.setRole("ADMIN");
        testUser.setEnabled(true);
        when(staffUserRepository.findByUsername("testadmin")).thenReturn(Optional.of(testUser));
        when(parkingService.getAllSlots()).thenReturn(Collections.emptyList());
    }

    private RequestPostProcessor fromIp(String ip) {
        return request -> {
            ((MockHttpServletRequest) request).setRemoteAddr(ip);
            return request;
        };
    }

    private LoginRequest loginRequest(String username, String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder loginPost(
            String username, String password, String ip) throws Exception {
        return post("/api/auth/login")
                .with(fromIp(ip))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest(username, password)));
    }

    @Test
    void shouldAllowLegitimateStaffLogin_UnderThreshold() throws Exception {
        mockMvc.perform(loginPost("testadmin", "Test@123", "10.10.0.1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.token").exists());
    }

    @Test
    void shouldRateLimitLogin_OnlyAfterThreshold() throws Exception {
        // capacity = 2: first two attempts reach the controller (401 bad creds),
        // the third is rejected by the rate limiter before reaching it
        mockMvc.perform(loginPost("testadmin", "wrong", "10.10.0.2"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(loginPost("testadmin", "wrong", "10.10.0.2"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(loginPost("testadmin", "wrong", "10.10.0.2"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("Rate limit exceeded"));
    }

    @Test
    void shouldNotAffectPublicEndpoints_WhenAuthBucketExhausted() throws Exception {
        String ip = "10.10.0.3";
        // Exhaust the auth bucket for this IP (capacity = 2)
        mockMvc.perform(loginPost("testadmin", "wrong", ip));
        mockMvc.perform(loginPost("testadmin", "wrong", ip));
        mockMvc.perform(loginPost("testadmin", "wrong", ip)); // now exhausted

        // Public customer endpoint must still work - it uses a different bucket
        mockMvc.perform(get("/api/parking-slots").with(fromIp(ip)))
                .andExpect(status().isOk());

        // /api/auth/me without token still returns 401 (not 429) - general bucket
        mockMvc.perform(get("/api/auth/me").with(fromIp(ip)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldProtectAgainstBruteForce_AfterThreshold() throws Exception {
        String ip = "10.10.0.4";
        // Simulate a brute-force burst: first `capacity` attempts reach the
        // controller (401), everything after is rejected by the rate limiter
        int[] expected = {401, 401, 429, 429, 429};
        for (int expectedStatus : expected) {
            int actual = mockMvc.perform(loginPost("admin", "guess", ip))
                    .andReturn().getResponse().getStatus();
            org.assertj.core.api.Assertions.assertThat(actual).isEqualTo(expectedStatus);
        }
    }
}
