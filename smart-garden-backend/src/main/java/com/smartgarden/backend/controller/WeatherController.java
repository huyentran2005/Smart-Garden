package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.WeatherForecastResponse;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.service.WeatherService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/weather")
public class WeatherController {

	private static final int MAX_HOURS = 72;

	private final WeatherService weatherService;

	public WeatherController(WeatherService weatherService) {
		this.weatherService = weatherService;
	}

	@GetMapping("/forecast")
	public WeatherForecastResponse forecast(@RequestParam(defaultValue = "24") int hours) {
		if (hours < 1 || hours > MAX_HOURS) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_HOURS",
					"hours phải từ 1 đến " + MAX_HOURS + ".");
		}
		return weatherService.getForecast(hours);
	}
}
