package com.smartgarden.backend.dto;

import java.time.LocalDate;
import java.util.List;

public record SensorStatisticsResponse(
		LocalDate from,
		LocalDate to,
		String timezone,
		Granularity granularity,
		long sampleCount,
		SensorSummary summary,
		List<SensorSeriesPoint> series) {
}
