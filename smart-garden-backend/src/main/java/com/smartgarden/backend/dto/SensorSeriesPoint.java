package com.smartgarden.backend.dto;

import java.time.Instant;

public record SensorSeriesPoint(
		Instant time,
		Double temperature,
		Double airHumidity,
		Double soil,
		Double light,
		long samples) {
}
