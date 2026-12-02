package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.service.SensorReadingService;
import com.smartgarden.backend.service.ZoneAccessService;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sensor-readings")
public class SensorReadingController {

	private final ZoneAccessService access;

	private final SensorReadingService sensorReadingService;

	public SensorReadingController(ZoneAccessService access, SensorReadingService sensorReadingService) {
		this.access = access;
		this.sensorReadingService = sensorReadingService;
	}

	@GetMapping("/latest")
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public ResponseEntity<LatestSensorReadingResponse> getLatestReading(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return sensorReadingService.findLatestReading(gardenZone.getDeviceId())
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.notFound().build());
	}
}
