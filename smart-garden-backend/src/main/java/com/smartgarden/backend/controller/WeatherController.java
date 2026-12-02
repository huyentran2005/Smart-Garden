package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.WeatherForecastResponse;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.service.WeatherService;
import com.smartgarden.backend.service.ZoneAccessService;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/weather")
public class WeatherController {

	private final ZoneAccessService access;

	private static final int MAX_HOURS = 72;

	private final WeatherService weatherService;

	public WeatherController(ZoneAccessService access, WeatherService weatherService) {
		this.access = access;
		this.weatherService = weatherService;
	}

	@GetMapping("/forecast")
	public WeatherForecastResponse forecast(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId, @RequestParam(defaultValue = "24") int hours) {
		access.requireOwnedZone(zoneId, userId);
		if (hours < 1 || hours > MAX_HOURS) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_HOURS",
					"hours phải từ 1 đến " + MAX_HOURS + ".");
		}
		return weatherService.getForecast(hours);
	}
}
