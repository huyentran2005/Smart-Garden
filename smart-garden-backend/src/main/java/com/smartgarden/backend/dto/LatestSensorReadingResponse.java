package com.smartgarden.backend.dto;

import java.time.Instant;

public record LatestSensorReadingResponse(
		Instant recordedAt,
		Double temperature,
		Double airHumidity,
		Double soil,
		Double light,
		Short pumpStatus,
		Short waterStatus) {
}
