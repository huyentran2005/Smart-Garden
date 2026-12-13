package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.DeviceCommandResponse;
import com.smartgarden.backend.dto.PumpStartRequest;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.entity.DeviceCommand.Action;
import com.smartgarden.backend.entity.DeviceCommand.State;
import com.smartgarden.backend.service.PumpControlService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.concurrent.TimeUnit;

@RestController
public class PumpController {
	private final PumpControlService pump;

	public PumpController(PumpControlService pump) {
		this.pump = pump;
	}

	@GetMapping({"/api/pump", "/api/pump/status", "/api/devices/{deviceId}/pump/status"})
	public PumpStatusResponse getStatus(@PathVariable(required = false) String deviceId) {
		return pump.getStatus(deviceId);
	}

	@PostMapping({"/api/pump/on", "/api/devices/{deviceId}/pump/on"})
	public ResponseEntity<?> turnOn(@PathVariable(required = false) String deviceId,
			@RequestBody(required = false) @Valid PumpStartRequest request) {
		return submit(deviceId, Action.ON, request == null ? null : request.durationSeconds());
	}

	@PostMapping({"/api/pump/off", "/api/devices/{deviceId}/pump/off"})
	public ResponseEntity<?> turnOff(@PathVariable(required = false) String deviceId) {
		return submit(deviceId, Action.OFF, null);
	}

	@PostMapping({"/api/pump/auto", "/api/devices/{deviceId}/pump/auto"})
	public ResponseEntity<?> automatic(@PathVariable(required = false) String deviceId) {
		return submit(deviceId, Action.AUTO, null);
	}

	@GetMapping("/api/devices/{deviceId}/commands/{commandId}")
	public DeviceCommandResponse getCommand(@PathVariable String deviceId, @PathVariable String commandId) {
		return pump.getCommand(deviceId, commandId);
	}

	private ResponseEntity<?> submit(String deviceId, Action action, Integer duration) {
		DeviceCommandResponse command = pump.submit(deviceId, action, duration);
		URI location = URI.create("/api/devices/" + command.deviceId() + "/commands/" + command.commandId());
		if (deviceId != null) return ResponseEntity.accepted().location(location).body(command);

		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
		while (command.state() == State.PENDING || command.state() == State.PUBLISHED) {
			if (System.nanoTime() >= deadline) break;
			try {
				Thread.sleep(100);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
			command = pump.getCommand(command.deviceId(), command.commandId());
		}
		if (command.state() == State.ACCEPTED) {
			PumpStatusResponse status = pump.getStatus(command.deviceId());
			return ResponseEntity.ok().location(location).body(new PumpStatusResponse(command.deviceId(), true,
					command.pump(), command.waterAvailable(), command.mode(), status.stopReason(),
					status.remainingSeconds(), status.lastStatusReceivedAt(), status.activeRun(), command.message()));
		}
		HttpStatus status = switch (command.state()) {
			case REJECTED -> HttpStatus.CONFLICT;
			case SUPERSEDED -> HttpStatus.CONFLICT;
			case INTERRUPTED_UNKNOWN -> HttpStatus.BAD_GATEWAY;
			case EXPIRED -> HttpStatus.SERVICE_UNAVAILABLE;
			default -> HttpStatus.GATEWAY_TIMEOUT;
		};
		return ResponseEntity.status(status).location(location).body(command);
	}
}
