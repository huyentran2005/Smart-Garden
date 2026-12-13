package com.smartgarden.backend.controller;

import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.service.DeviceRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
public class DeviceController {
	private final DeviceRegistry registry;

	public DeviceController(DeviceRegistry registry) {
		this.registry = registry;
	}

	public record RegisterDevice(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,32}") String deviceId,
			@NotBlank @Size(max = 100) String displayName) {}

	public record DeviceResponse(String deviceId, String displayName, Instant createdAt) {
		static DeviceResponse from(Device device) {
			return new DeviceResponse(device.getDeviceId(), device.getDisplayName(), device.getCreatedAt());
		}
	}

	@PostMapping("/api/devices")
	@ResponseStatus(HttpStatus.CREATED)
	public DeviceResponse register(@AuthenticationPrincipal Jwt user, @RequestBody @Valid RegisterDevice request) {
		return DeviceResponse.from(registry.register(request.deviceId(), request.displayName(), Long.valueOf(user.getSubject())));
	}

	@GetMapping("/api/devices")
	public List<DeviceResponse> list(@AuthenticationPrincipal Jwt user) {
		return registry.listOwned(Long.valueOf(user.getSubject())).stream().map(DeviceResponse::from).toList();
	}
}
