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
import com.smartparking.service.RateLimitingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class,
        AuthService.class, PasswordConfig.class})
@TestPropertySource(properties = {
        "jwt.secret=test-only-jwt-secret-key-for-unit-tests-32b",
        "jwt.access-token-expiration-ms=900000",
        "jwt.issuer=smart-parking-system-test",
        "jwt.audience=smart-parking-staff-test"})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private StaffUserRepository staffUserRepository;

    @MockBean
    private RateLimitingService rateLimitingService;

    private StaffUser testUser;

    @BeforeEach
    void setUp() {
        when(rateLimitingService.isLockAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isBookAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isReceiptAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isViewAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isGeneralAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isAuthAllowed(anyString())).thenReturn(true);

        testUser = new StaffUser();
        testUser.setId(1L);
        testUser.setUsername("testadmin");
        testUser.setPassword(passwordEncoder.encode("Test@123"));
        testUser.setFullName("Test Admin");
        testUser.setRole("ADMIN");
        testUser.setEnabled(true);

        when(staffUserRepository.findByUsername("testadmin")).thenReturn(Optional.of(testUser));
    }

    private LoginRequest loginRequest(String username, String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }

    @Test
    void shouldLoginSuccessfully_WithCorrectCredentials() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest("testadmin", "Test@123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.username").value("testadmin"))
                .andExpect(jsonPath("$.fullName").value("Test Admin"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.token").value(notNullValue()));
    }

    @Test
    void shouldRejectLogin_WithIncorrectPassword() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest("testadmin", "WrongPassword"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid username or password."));
    }

    @Test
    void shouldRejectLogin_WithUnknownUser() throws Exception {
        when(staffUserRepository.findByUsername("nobody")).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest("nobody", "Test@123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldRejectLogin_WhenAccountDisabled() throws Exception {
        testUser.setEnabled(false);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest("testadmin", "Test@123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Account is disabled."));
    }

    @Test
    void shouldReturnMe_WhenValidBearerTokenProvided() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.username").value("testadmin"))
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void shouldReturnUnauthorizedForMe_WhenTokenMissing() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturnUnauthorizedForMe_WhenTokenInvalid() throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldLogoutSuccessfully_WithValidToken() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    // ---------- Change password ----------

    private String changePasswordBody(String current, String newPwd, String confirm) throws Exception {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + newPwd
                + "\",\"confirmPassword\":\"" + confirm + "\"}";
    }

    @Test
    void shouldChangePassword_WithValidTokenAndCorrectCurrentPassword() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordBody("Test@123", "NewPass@456", "NewPass@456")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        org.mockito.Mockito.verify(staffUserRepository).save(testUser);
        org.junit.jupiter.api.Assertions.assertTrue(
                passwordEncoder.matches("NewPass@456", testUser.getPassword()));
    }

    @Test
    void shouldRejectChangePassword_WithoutToken() throws Exception {
        mockMvc.perform(post("/api/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordBody("Test@123", "NewPass@456", "NewPass@456")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectChangePassword_WithWrongCurrentPassword() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordBody("WrongCurrent", "NewPass@456", "NewPass@456")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Current password is incorrect."));
    }

    @Test
    void shouldRejectChangePassword_WhenPasswordsDoNotMatch() throws Exception {
        String token = jwtService.generateToken(testUser);

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordBody("Test@123", "NewPass@456", "Different@789")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }
}
