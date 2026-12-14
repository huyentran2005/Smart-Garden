package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.service.SensorReadingService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping({"/api/sensor-readings", "/api/devices/{deviceId}/sensor-readings"})
public class SensorReadingController {

	private final SensorReadingService sensorReadingService;

	public SensorReadingController(SensorReadingService sensorReadingService) {
		this.sensorReadingService = sensorReadingService;
	}

	@GetMapping("/latest")
	public ResponseEntity<LatestSensorReadingResponse> getLatestReading(@PathVariable(required = false) String deviceId) {
		return sensorReadingService.findLatestReading(deviceId)
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.notFound().build());
	}

	@GetMapping("/history")
	public List<LatestSensorReadingResponse> history(@PathVariable(required = false) String deviceId,
			@RequestParam(required = false) Instant before, @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit) {
		return sensorReadingService.history(deviceId, before, limit);
	}
}
