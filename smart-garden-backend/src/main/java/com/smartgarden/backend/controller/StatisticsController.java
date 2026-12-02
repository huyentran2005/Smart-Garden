package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.Granularity;
import com.smartgarden.backend.dto.SensorStatisticsResponse;
import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.dto.WateringStatisticsResponse;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.service.SensorStatisticsService;
import com.smartgarden.backend.service.WateringStatisticsService;
import com.smartgarden.backend.service.ZoneAccessService;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/statistics")
public class StatisticsController {

	private final ZoneAccessService access;

	private final SensorStatisticsService sensorStatisticsService;
	private final WateringStatisticsService wateringStatisticsService;

	public StatisticsController(
			ZoneAccessService access, SensorStatisticsService sensorStatisticsService,
			WateringStatisticsService wateringStatisticsService) {
		this.access = access;
		this.sensorStatisticsService = sensorStatisticsService;
		this.wateringStatisticsService = wateringStatisticsService;
	}

	@GetMapping("/sensors")
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public SensorStatisticsResponse sensors(
			@CurrentUserId Long userId, @RequestParam @Positive Long zoneId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return sensorStatisticsService.getStatistics(gardenZone.getDeviceId(), from, to, granularity);
	}

	@GetMapping("/watering")
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public WateringStatisticsResponse watering(
			@CurrentUserId Long userId, @RequestParam @Positive Long zoneId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return wateringStatisticsService.getStatistics(gardenZone, from, to);
	}

	@GetMapping("/watering/runs")
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public List<WateringRunResponse> wateringRuns(
			@CurrentUserId Long userId, @RequestParam @Positive Long zoneId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(defaultValue = "false") boolean includeAttempts) {
		Zone gardenZone = access.requireOwnedZone(zoneId, userId);
		return wateringStatisticsService.getHistory(gardenZone, from, to, includeAttempts);
	}
}
