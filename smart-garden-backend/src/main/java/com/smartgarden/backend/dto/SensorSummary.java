package com.smartgarden.backend.dto;

public record SensorSummary(
		MetricSummary temperature,
		MetricSummary airHumidity,
		MetricSummary soil,
		MetricSummary light) {
}
