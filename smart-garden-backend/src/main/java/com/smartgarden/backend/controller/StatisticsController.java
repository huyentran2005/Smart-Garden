package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.Granularity;
import com.smartgarden.backend.dto.SensorStatisticsResponse;
import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.dto.WateringStatisticsResponse;
import com.smartgarden.backend.service.SensorStatisticsService;
import com.smartgarden.backend.service.WateringStatisticsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping({"/api/statistics", "/api/devices/{deviceId}/statistics"})
public class StatisticsController {

	private final SensorStatisticsService sensorStatisticsService;
	private final WateringStatisticsService wateringStatisticsService;

	public StatisticsController(
			SensorStatisticsService sensorStatisticsService,
			WateringStatisticsService wateringStatisticsService) {
		this.sensorStatisticsService = sensorStatisticsService;
		this.wateringStatisticsService = wateringStatisticsService;
	}

	@GetMapping("/sensors")
	public SensorStatisticsResponse sensors(
			@PathVariable(required = false) String deviceId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity) {
		return sensorStatisticsService.getStatistics(deviceId, from, to, granularity);
	}

	@GetMapping("/watering")
	public WateringStatisticsResponse watering(
			@PathVariable(required = false) String deviceId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return wateringStatisticsService.getStatistics(deviceId, from, to);
	}

	@GetMapping("/watering/runs")
	public List<WateringRunResponse> wateringRuns(
			@PathVariable(required = false) String deviceId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(defaultValue = "false") boolean includeAttempts) {
		return wateringStatisticsService.getHistory(deviceId, from, to, includeAttempts);
	}
}
