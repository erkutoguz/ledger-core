package io.github.erkutoguz.ledgercore.auth;

import io.github.erkutoguz.ledgercore.auth.dto.LoginRequest;
import io.github.erkutoguz.ledgercore.auth.dto.LoginResponse;
import io.github.erkutoguz.ledgercore.auth.dto.RegisterRequest;
import io.github.erkutoguz.ledgercore.auth.dto.RegisterResponse;
import io.github.erkutoguz.ledgercore.common.exception.AccountDisabledException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import io.github.erkutoguz.ledgercore.common.exception.UnauthorizedException;
import io.github.erkutoguz.ledgercore.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Service
public class AuthService {

    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";


    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        if (request == null) {
            throw new InvalidArgumentException("Register request must not be null");
        }

        String normalizedEmail = User.normalizeEmail(request.email());
        validatePasswordForRegistration(request.password());

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new InvalidStateException("Email is already registered");
        }

        String passwordHash = passwordEncoder.encode(request.password());
        User user = User.create(normalizedEmail, passwordHash);
        User savedUser = userRepository.save(user);

        return new RegisterResponse(savedUser.getId(), savedUser.getEmail(), savedUser.getCreatedAt());
    }

    @Transactional
    public LoginResponse login(LoginRequest request) {
        if (request == null || request.email() == null || request.password() == null) {
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }

        String normalizedEmail = User.normalizeEmail(request.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())
                || user.getStatus() != UserStatus.ACTIVE) {
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }

        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = refreshTokenService.issue(user.getId());
        return new LoginResponse(
                accessToken,
                refreshToken,
                "Bearer",
                jwtService.getAccessTokenExpirationSeconds()
        );
    }

    @Transactional(noRollbackFor = AccountDisabledException.class)
    public LoginResponse refresh(String rawRefreshToken) {
        UUID userId = refreshTokenService.consume(rawRefreshToken);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AccountDisabledException("User account is disabled");
        }

        String accessToken = jwtService.generateAccessToken(user);
        String newRefreshToken = refreshTokenService.issue(user.getId());

        return new LoginResponse(
                accessToken,
                newRefreshToken,
                "Bearer",
                jwtService.getAccessTokenExpirationSeconds()
        );
    }


    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revoke(rawRefreshToken);
    }


    private void validatePasswordForRegistration(String password) {
        if (password == null || password.isBlank()) {
            throw new InvalidArgumentException("Password must not be blank");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new InvalidArgumentException("Password must be at least 8 characters long");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new InvalidArgumentException("Password must not exceed 72 bytes in UTF-8");
        }
    }
}
