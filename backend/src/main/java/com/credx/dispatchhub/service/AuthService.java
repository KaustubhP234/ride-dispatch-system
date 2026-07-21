package com.credx.dispatchhub.service;

import com.credx.dispatchhub.dto.request.LoginRequest;
import com.credx.dispatchhub.dto.request.RegisterRequest;
import com.credx.dispatchhub.dto.response.AuthResponse;
import com.credx.dispatchhub.dto.response.UserResponse;
import com.credx.dispatchhub.entity.DriverProfile;
import com.credx.dispatchhub.entity.RiderProfile;
import com.credx.dispatchhub.entity.User;
import com.credx.dispatchhub.enums.DriverStatus;
import com.credx.dispatchhub.enums.UserRole;
import com.credx.dispatchhub.exception.DuplicateResourceException;
import com.credx.dispatchhub.exception.InvalidCredentialsException;
import com.credx.dispatchhub.repository.DriverProfileRepository;
import com.credx.dispatchhub.repository.RiderProfileRepository;
import com.credx.dispatchhub.repository.UserRepository;
import com.credx.dispatchhub.security.JwtService;
import com.credx.dispatchhub.util.PhoneNumberNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final DriverProfileRepository driverProfileRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.email())) {
            throw new DuplicateResourceException("An account with this email already exists");
        }

        // C1 fix: the register endpoint is public (permitAll in SecurityConfig)
        // and RegisterRequest.role is a client-supplied field. Without this
        // check, anyone could self-register with role=ADMIN and receive a
        // valid admin JWT. Only RIDER and DRIVER are legitimate self-service
        // signups - the frontend's own registration form only ever offers
        // those two - so ADMIN is rejected here regardless of what the raw
        // API request contains. Admin accounts are provisioned out-of-band
        // (see DataLoader / a future internal admin-management endpoint).
        if (request.role() == UserRole.ADMIN) {
            throw new IllegalArgumentException(
                    "Cannot self-register with the ADMIN role. Contact an existing administrator.");
        }

        String normalizedPhoneNumber = PhoneNumberNormalizer.normalize(request.phoneNumber());

        User user = User.builder()
                .email(request.email())
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName())
                .phoneNumber(normalizedPhoneNumber)
                .role(request.role())
                .enabled(true)
                .build();

        user = userRepository.save(user);

        if (user.getRole() == UserRole.DRIVER) {
            DriverProfile driverProfile = DriverProfile.builder()
                    .user(user)
                    .vehicleMake("Unspecified")
                    .vehicleModel("Unspecified")
                    .licensePlate("PENDING-" + user.getId())
                    .status(DriverStatus.OFFLINE)
                    .build();
            driverProfileRepository.save(driverProfile);
        } else if (user.getRole() == UserRole.RIDER) {
            RiderProfile riderProfile = RiderProfile.builder()
                    .user(user)
                    .build();
            riderProfileRepository.save(riderProfile);
        }

        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole().name());
        return AuthResponse.builder()
                .token(token)
                .tokenType("Bearer")
                .expiresInMs(jwtService.getExpirationMs())
                .user(toUserResponse(user))
                .build();
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.email())
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        if (!user.isEnabled()) {
            throw new InvalidCredentialsException("This account has been disabled");
        }

        String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole().name());
        return AuthResponse.builder()
                .token(token)
                .tokenType("Bearer")
                .expiresInMs(jwtService.getExpirationMs())
                .user(toUserResponse(user))
                .build();
    }

    private UserResponse toUserResponse(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .phoneNumber(user.getPhoneNumber())
                .role(user.getRole())
                .build();
    }
}
