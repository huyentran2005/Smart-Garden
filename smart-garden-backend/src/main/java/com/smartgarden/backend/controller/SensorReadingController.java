package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.service.SensorReadingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sensor-readings")
public class SensorReadingController {

	private final SensorReadingService sensorReadingService;

	public SensorReadingController(SensorReadingService sensorReadingService) {
		this.sensorReadingService = sensorReadingService;
	}

	@GetMapping("/latest")
	public ResponseEntity<LatestSensorReadingResponse> getLatestReading() {
		return sensorReadingService.findLatestReading()
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.notFound().build());
	}
}
