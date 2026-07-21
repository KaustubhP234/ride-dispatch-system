package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.request.RegisterRequest;
import com.credx.dispatchhub.dto.response.AuthResponse;
import com.credx.dispatchhub.entity.User;
import com.credx.dispatchhub.enums.UserRole;
import com.credx.dispatchhub.exception.DuplicateResourceException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.repository.RiderProfileRepository;
import com.credx.dispatchhub.repository.UserRepository;
import com.credx.dispatchhub.security.JwtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Regression coverage for C1 (ADMIN self-registration privilege escalation)
 * and H4 (phone number normalization wired into registration).
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private DriverProfileRepository driverProfileRepository;
    @Mock
    private RiderProfileRepository riderProfileRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;

    private AuthService authService;

    private AuthService newAuthService() {
        return new AuthService(userRepository, driverProfileRepository, riderProfileRepository,
                passwordEncoder, jwtService);
    }

    @Test
    void registerRejectsAdminRoleEvenThoughItIsAValidEnumValue() {
        authService = newAuthService();
        RegisterRequest request = new RegisterRequest(
                "attacker@example.com", "Password123!", "Attacker McAttackface",
                "4155550199", UserRole.ADMIN);

        when(userRepository.existsByEmail(request.email())).thenReturn(false);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot self-register with the ADMIN role");

        // Nothing should have been persisted - the rejection must happen
        // before any User row is written.
        verify(userRepository, never()).save(any());
    }

    @Test
    void registerAllowsRiderRoleAndNormalizesPhoneNumber() {
        authService = newAuthService();
        RegisterRequest request = new RegisterRequest(
                "rider@example.com", "Password123!", "Riya Sharma",
                "(415) 555-0199", UserRole.RIDER);

        when(userRepository.existsByEmail(request.email())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("hashed");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(42L);
            return u;
        });
        when(jwtService.generateToken(any(), any(), any())).thenReturn("fake-jwt");
        when(jwtService.getExpirationMs()).thenReturn(3_600_000L);

        AuthResponse response = authService.register(request);

        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(savedUser.capture());

        // H4: whatever format the user typed, the persisted number is E.164.
        assertThat(savedUser.getValue().getPhoneNumber()).isEqualTo("+14155550199");
        assertThat(response.getUser().getRole()).isEqualTo(UserRole.RIDER);

        // A RiderProfile should be created for a RIDER registration, and no
        // DriverProfile.
        verify(riderProfileRepository).save(any());
        verify(driverProfileRepository, never()).save(any());
    }

    @Test
    void registerRejectsUnparseablePhoneNumberBeforePersistingAnything() {
        authService = newAuthService();
        RegisterRequest request = new RegisterRequest(
                "rider2@example.com", "Password123!", "Marcus Lee", "123", UserRole.RIDER);

        when(userRepository.existsByEmail(request.email())).thenReturn(false);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(IllegalArgumentException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    void registerRejectsDuplicateEmailBeforeCheckingRoleOrPhone() {
        authService = newAuthService();
        RegisterRequest request = new RegisterRequest(
                "existing@example.com", "Password123!", "Someone", "4155550100", UserRole.RIDER);

        when(userRepository.existsByEmail(request.email())).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(DuplicateResourceException.class);
    }
}
