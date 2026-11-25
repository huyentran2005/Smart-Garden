package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.PumpStartRequest;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.service.PumpControlService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pump")
public class PumpController {

	private final PumpControlService pumpControlService;

	public PumpController(PumpControlService pumpControlService) {
		this.pumpControlService = pumpControlService;
	}

	@GetMapping("/status")
	public PumpStatusResponse getStatus() {
		return pumpControlService.getStatus();
	}

	@PostMapping("/on")
	public PumpStatusResponse turnOn(@RequestBody(required = false) @Valid PumpStartRequest request) {
		Integer duration = request == null ? null : request.durationSeconds();
		return pumpControlService.startManual(duration);
	}

	@PostMapping("/off")
	public PumpStatusResponse turnOff() {
		return pumpControlService.stopManual();
	}

	@PostMapping("/auto")
	public PumpStatusResponse setAutomatic() {
		return pumpControlService.setAutomatic();
	}
}
