package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.dto.DeviceCommandResponse;
import com.smartgarden.backend.dto.PumpStartRequest;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.entity.DeviceCommand.Action;
import com.smartgarden.backend.service.GardenService;
import com.smartgarden.backend.service.GardenService.GardenResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/gardens")
public class GardenController {
	private final GardenService gardens;

	public GardenController(GardenService gardens) {
		this.gardens = gardens;
	}

	public record CreateGarden(@NotBlank @Size(max = 100) String name) {}

	public record AssignDevice(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,32}") String deviceId) {}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public GardenResponse create(@AuthenticationPrincipal Jwt user, @Valid @RequestBody CreateGarden request) {
		return gardens.create(Long.valueOf(user.getSubject()), request.name());
	}

	@GetMapping
	public List<GardenResponse> list(@AuthenticationPrincipal Jwt user) {
		return gardens.list(Long.valueOf(user.getSubject()));
	}

	@GetMapping("/{gardenId}")
	public GardenResponse get(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId) {
		return gardens.get(Long.valueOf(user.getSubject()), gardenId);
	}

	@PutMapping("/{gardenId}/device")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void assign(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId,
			@Valid @RequestBody AssignDevice request) {
		gardens.assignDevice(Long.valueOf(user.getSubject()), gardenId, request.deviceId());
	}

	@GetMapping("/{gardenId}/pump/status")
	public PumpStatusResponse pumpStatus(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId) {
		return gardens.get(Long.valueOf(user.getSubject()), gardenId).pump();
	}

	@PostMapping("/{gardenId}/pump/on")
	public ResponseEntity<DeviceCommandResponse> turnOn(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId,
			@RequestBody(required = false) @Valid PumpStartRequest request) {
		return submit(user, gardenId, Action.ON, request == null ? null : request.durationSeconds());
	}

	@PostMapping("/{gardenId}/pump/off")
	public ResponseEntity<DeviceCommandResponse> turnOff(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId) {
		return submit(user, gardenId, Action.OFF, null);
	}

	@PostMapping("/{gardenId}/pump/auto")
	public ResponseEntity<DeviceCommandResponse> automatic(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId) {
		return submit(user, gardenId, Action.AUTO, null);
	}

	@GetMapping("/{gardenId}/commands/{commandId}")
	public DeviceCommandResponse command(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId,
			@PathVariable String commandId) {
		return gardens.getPumpCommand(Long.valueOf(user.getSubject()), gardenId, commandId);
	}

	private ResponseEntity<DeviceCommandResponse> submit(Jwt user, Long gardenId, Action action, Integer duration) {
		var command = gardens.submitPumpCommand(Long.valueOf(user.getSubject()), gardenId, action, duration);
		var location = URI.create("/api/gardens/" + gardenId + "/commands/" + command.commandId());
		return ResponseEntity.accepted().location(location).body(command);
	}

	@GetMapping("/{gardenId}/sensor-readings/history")
	public List<LatestSensorReadingResponse> sensorHistory(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId,
			@RequestParam(required = false) Instant before, @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit) {
		return gardens.sensorHistory(Long.valueOf(user.getSubject()), gardenId, before, limit);
	}

	@GetMapping("/{gardenId}/watering/runs")
	public List<WateringRunResponse> wateringHistory(@AuthenticationPrincipal Jwt user, @PathVariable Long gardenId,
			@RequestParam(required = false) Instant before, @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit) {
		return gardens.wateringHistory(Long.valueOf(user.getSubject()), gardenId, before, limit);
	}
}
