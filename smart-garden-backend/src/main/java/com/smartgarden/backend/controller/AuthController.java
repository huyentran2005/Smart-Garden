package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.SecurityConfig;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.AppUserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
	private static final Duration TOKEN_LIFETIME = Duration.ofHours(1);

	private final AppUserRepository users;
	private final JdbcClient jdbc;
	private final PasswordEncoder passwords;
	private final JwtEncoder tokens;
	private final Clock clock;
	private final String dummyPasswordHash;

	public AuthController(AppUserRepository users, JdbcClient jdbc, PasswordEncoder passwords, JwtEncoder tokens, Clock clock) {
		this.users = users;
		this.jdbc = jdbc;
		this.passwords = passwords;
		this.tokens = tokens;
		this.clock = clock;
		this.dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
	}

	public record Credentials(@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(min = 8, max = 72) String password) {}

	public record AuthResponse(Long userId, String email, String accessToken, String tokenType, long expiresIn) {}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public AuthResponse register(@Valid @RequestBody Credentials request) {
		if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "Password must be at most 72 UTF-8 bytes");
		}
		String email = request.email().toLowerCase(Locale.ROOT);
		Long id = jdbc.sql("""
				INSERT INTO app_user (email, password_hash, created_at)
				VALUES (:email, :passwordHash, :createdAt)
				ON CONFLICT (email) DO NOTHING
				RETURNING id
				""")
				.param("email", email)
				.param("passwordHash", passwords.encode(request.password()))
				.param("createdAt", Timestamp.from(clock.instant()))
				.query(Long.class).optional()
				.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "Email is already registered"));
		return issueToken(id, email);
	}

	@PostMapping("/login")
	public AuthResponse login(@Valid @RequestBody Credentials request) {
		var user = users.findByEmail(request.email().toLowerCase(Locale.ROOT));
		String hash = user.map(account -> account.getPasswordHash()).orElse(dummyPasswordHash);
		if (request.password().getBytes(StandardCharsets.UTF_8).length > 72
				|| !passwords.matches(request.password(), hash) || user.isEmpty()) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
		}
		var account = user.orElseThrow();
		return issueToken(account.getId(), account.getEmail());
	}

	private AuthResponse issueToken(Long id, String email) {
		var now = clock.instant();
		var claims = JwtClaimsSet.builder().issuer(SecurityConfig.JWT_ISSUER).subject(id.toString())
				.issuedAt(now).expiresAt(now.plus(TOKEN_LIFETIME)).build();
		var header = JwsHeader.with(MacAlgorithm.HS256).build();
		String token = tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		return new AuthResponse(id, email, token, "Bearer", TOKEN_LIFETIME.toSeconds());
	}
}
