package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.PumpStartRequest;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.service.PumpControlService;
import com.smartgarden.backend.service.ZoneAccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pump")
public class PumpController {

	private final ZoneAccessService access;

	private final PumpControlService pumpControlService;

	public PumpController(ZoneAccessService access, PumpControlService pumpControlService) {
		this.access = access;
		this.pumpControlService = pumpControlService;
	}

	@GetMapping("/status")
	public PumpStatusResponse getStatus(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return pumpControlService.getStatus(gardenZone);
	}

	@PostMapping("/on")
	public PumpStatusResponse turnOn(
			@CurrentUserId Long userId, @RequestBody @Valid PumpStartRequest request) {
		Zone gardenZone = access.requireOwnedZone(request.zoneId(), userId);
		return pumpControlService.startManual(gardenZone, request.durationSeconds());
	}

	@PostMapping("/off")
	public PumpStatusResponse turnOff(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return pumpControlService.stopManual(gardenZone);
	}

	@PostMapping("/auto")
	public PumpStatusResponse setAutomatic(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return pumpControlService.setAutomatic(gardenZone);
	}
}
