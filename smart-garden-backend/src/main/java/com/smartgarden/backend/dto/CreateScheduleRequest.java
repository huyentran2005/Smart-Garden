package com.smartgarden.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalTime;
import java.util.List;

public record CreateScheduleRequest(
		@NotNull @Positive Long zoneId,
		@NotEmpty List<@NotNull @Min(1) @Max(7) Integer> daysOfWeek,
		@NotNull LocalTime startTime,
		@NotNull @Min(1) Integer durationSeconds,
		Boolean enabled) {
}
