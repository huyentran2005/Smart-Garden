package com.smartgarden.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "weather")
public record WeatherProperties(
		String baseUrl,
		String locationName,
		double latitude,
		double longitude,
		String timezone,
		int forecastDays,
		Duration cacheTtl,
		Duration connectTimeout,
		Duration readTimeout) {
}
