package com.smartparking.service;

import com.smartparking.entity.StaffUser;
import com.smartparking.repository.StaffUserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Service for staff authentication. Credentials are verified with BCrypt and
 * the resulting identity is carried by a signed JWT (see {@link JwtService});
 * no HTTP session is used.
 */
@Service
public class AuthService {

    private final StaffUserRepository staffUserRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(StaffUserRepository staffUserRepository, PasswordEncoder passwordEncoder) {
        this.staffUserRepository = staffUserRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Authenticates a user by username and password.
     * Checks if user is enabled.
     */
    public StaffUser authenticate(String username, String password) {
        Optional<StaffUser> oUser = staffUserRepository.findByUsername(username);
        if (oUser.isEmpty()) {
            throw new IllegalArgumentException("Invalid username or password.");
        }
        StaffUser user = oUser.get();
        if (Boolean.FALSE.equals(user.getEnabled())) {
            throw new IllegalArgumentException("Account is disabled.");
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new IllegalArgumentException("Invalid username or password.");
        }
        return user;
    }

    /**
     * Changes the password for the currently authenticated staff user.
     * Verifies the current password before applying the new BCrypt hash.
     *
     * @throws IllegalArgumentException if the current password is wrong,
     *                                  the new passwords do not match, or
     *                                  the new password is too short
     */
    public void changePassword(StaffUser user, String currentPassword,
                               String newPassword, String confirmPassword) {
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }
        if (newPassword == null || newPassword.length() < 6) {
            throw new IllegalArgumentException("New password must be at least 6 characters.");
        }
        if (!newPassword.equals(confirmPassword)) {
            throw new IllegalArgumentException("New password and confirmation do not match.");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        staffUserRepository.save(user);
    }

    /**
     * Retrieves the currently authenticated staff user from the security
     * context populated by the JWT filter.
     */
    public Optional<StaffUser> getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof StaffUser user) {
            return Optional.of(user);
        }
        return Optional.empty();
    }
}
