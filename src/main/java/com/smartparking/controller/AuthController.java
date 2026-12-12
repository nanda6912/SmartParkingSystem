package com.smartparking.controller;

import com.smartparking.dto.ChangePasswordRequest;
import com.smartparking.dto.LoginRequest;
import com.smartparking.dto.LoginResponse;
import com.smartparking.entity.StaffUser;
import com.smartparking.service.AuthService;
import com.smartparking.service.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;

import java.util.Optional;

/**
 * Controller for staff authentication endpoints.
 * Issues signed JWT Bearer tokens; no HTTP session is used.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final JwtService jwtService;

    public AuthController(AuthService authService, JwtService jwtService) {
        this.authService = authService;
        this.jwtService = jwtService;
    }

    /**
     * Authenticates staff credentials and returns a signed JWT access token.
     */
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest loginRequest) {
        try {
            StaffUser authenticatedUser = authService.authenticate(
                loginRequest.getUsername(),
                loginRequest.getPassword()
            );

            String token = jwtService.generateToken(authenticatedUser);

            LoginResponse response = new LoginResponse(
                true,
                authenticatedUser.getUsername(),
                authenticatedUser.getFullName(),
                authenticatedUser.getRole(),
                token
            );
            return ResponseEntity.ok(response);

        } catch (IllegalArgumentException e) {
            LoginResponse response = new LoginResponse(false, e.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        } catch (Exception e) {
            LoginResponse response = new LoginResponse(false, "An internal server error occurred.");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }
    }

    /**
     * Stateless logout. The client discards the token; the endpoint exists so
     * clients can confirm the session is over. Requires a valid token.
     */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        return ResponseEntity.ok().build();
    }

    /**
     * Changes the password of the currently authenticated staff user.
     * Requires a valid JWT; the current password must be supplied and correct.
     */
    @PostMapping("/change-password")
    public ResponseEntity<LoginResponse> changePassword(
            @Valid @RequestBody ChangePasswordRequest request) {
        Optional<StaffUser> currentUser = authService.getCurrentUser();
        if (currentUser.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            authService.changePassword(
                    currentUser.get(),
                    request.getCurrentPassword(),
                    request.getNewPassword(),
                    request.getConfirmPassword());
            return ResponseEntity.ok(new LoginResponse(true, "Password changed successfully."));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new LoginResponse(false, e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new LoginResponse(false, "An internal server error occurred."));
        }
    }

    /**
     * Returns the currently authenticated staff user identified by the JWT.
     */
    @GetMapping("/me")
    public ResponseEntity<LoginResponse> me() {
        Optional<StaffUser> currentUser = authService.getCurrentUser();
        if (currentUser.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        StaffUser user = currentUser.get();
        LoginResponse response = new LoginResponse(
            true,
            user.getUsername(),
            user.getFullName(),
            user.getRole()
        );
        return ResponseEntity.ok(response);
    }
}
