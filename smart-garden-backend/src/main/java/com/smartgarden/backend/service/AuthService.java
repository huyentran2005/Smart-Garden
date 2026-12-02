package com.smartgarden.backend.service;

import com.smartgarden.backend.config.SecurityConfig;
import com.smartgarden.backend.entity.AppUser;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Service
public class AuthService {

    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final Clock clock;
    private final Duration lifetime;
    private final String missingUserHash;

    public AuthService(AppUserRepository users, PasswordEncoder passwords, JwtEncoder encoder, Clock clock,
            @Value("${security.jwt-expires-minutes}") long expiresMinutes) {
        if (expiresMinutes < 1) {
            throw new IllegalArgumentException("JWT_EXPIRES_MINUTES must be positive");
        }
        this.users = users;
        this.passwords = passwords;
        this.encoder = encoder;
        this.clock = clock;
        this.lifetime = Duration.ofMinutes(expiresMinutes);
        this.missingUserHash = passwords.encode("unused-account-password");
    }

    public UserResponse register(String email, String password, String displayName) {
        if (oversizedPassword(password)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "Mật khẩu tối đa 72 byte UTF-8.");
        }
        try {
            return toResponse(users.saveAndFlush(new AppUser(normalize(email), passwords.encode(password),
                    displayName.strip(), clock.instant())));
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email đã được đăng ký.");
        }
    }

    public LoginResponse login(String email, String password) {
        AppUser user = users.findByNormalizedEmail(normalize(email)).orElse(null);
        String hash = user == null ? missingUserHash : user.getPasswordHash();
        if (oversizedPassword(password) || !passwords.matches(password, hash) || user == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng.");
        }
        Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plus(lifetime);
        var claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject(user.getId().toString())
                .issuedAt(issuedAt).expiresAt(expiresAt).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new LoginResponse(token, expiresAt, toResponse(user));
    }

    public UserResponse currentUser(Long userId) {
        return users.findById(userId).map(AuthService::toResponse).orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Tài khoản không còn tồn tại."));
    }

    private static boolean oversizedPassword(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > 72;
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static UserResponse toResponse(AppUser user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getCreatedAt());
    }

    public record UserResponse(Long id, String email, String displayName, Instant createdAt) {}
    public record LoginResponse(String accessToken, Instant expiresAt, UserResponse user) {

        @Override
        public String toString() {
            return "LoginResponse[expiresAt=" + expiresAt + "]";
        }
    }
}
