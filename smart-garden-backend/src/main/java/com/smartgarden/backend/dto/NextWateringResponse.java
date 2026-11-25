package com.smartgarden.backend.dto;

import java.time.Instant;
import java.time.LocalTime;

public record NextWateringResponse(
		Long scheduleId,
		Instant startsAt,
		int dayOfWeek,
		LocalTime startTime,
		int durationSeconds) {
}
