package com.smartgarden.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "pump")
public record PumpProperties(
		int maxRunSeconds,
		int cooldownSeconds,
		int statusPollSeconds,
		int sampleIntervalSeconds,
		int stopGraceSeconds) {
}
