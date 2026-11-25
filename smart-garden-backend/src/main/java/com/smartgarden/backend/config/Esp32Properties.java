package com.smartgarden.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "esp32")
public record Esp32Properties(
		String baseUrl,
		String apiKey,
		Duration connectTimeout,
		Duration readTimeout) {
}
