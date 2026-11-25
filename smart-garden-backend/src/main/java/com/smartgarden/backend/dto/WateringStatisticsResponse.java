package com.smartgarden.backend.dto;

import java.time.LocalDate;
import java.util.List;

public record WateringStatisticsResponse(
		LocalDate from,
		LocalDate to,
		String timezone,
		long totalCount,
		long totalSeconds,
		List<SourceStat> bySource,
		List<DayWateringStat> byDay) {
}
