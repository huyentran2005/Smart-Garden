package com.smartgarden.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "statistics")
public record StatisticsProperties(
		int maxRangeDays,
		int autoHourlyMaxDays,
		int hourlyMaxDays) {
}
