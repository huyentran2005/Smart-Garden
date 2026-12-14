package com.smartgarden.backend.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record WeatherForecastResponse(
		String location,
		double latitude,
		double longitude,
		Instant fetchedAt,
		boolean stale,
		CurrentWeather current,
		List<HourlyForecast> hourly,
		List<DailyForecast> daily,
		String attribution) {

	public record CurrentWeather(
			Instant time,
			Double temperature,
			Double humidity,
			Double precipitation,
			Integer weatherCode,
			String description) {
	}

	public record HourlyForecast(
			Instant time,
			Double temperature,
			Integer precipitationProbability,
			Double precipitation,
			Integer weatherCode,
			String description) {
	}

	public record DailyForecast(
			LocalDate date,
			Double temperatureMax,
			Double temperatureMin,
			Integer precipitationProbabilityMax,
			Double precipitationSum,
			Integer weatherCode,
			String description) {
	}
}
