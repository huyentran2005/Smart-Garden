package com.smartgarden.backend.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record ScheduleResponse(
		Long id,
		int dayOfWeek,
		LocalTime startTime,
		int durationSeconds,
		boolean enabled,
		List<LocalDate> skippedDates) {
}
