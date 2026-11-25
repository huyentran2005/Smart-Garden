package com.smartgarden.backend.dto;

import java.time.LocalDate;
import java.util.List;

public record DayWateringStat(
		LocalDate date,
		long count,
		long totalSeconds,
		List<SourceStat> bySource) {
}
