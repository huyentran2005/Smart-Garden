package com.smartgarden.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalTime;

public record UpdateScheduleRequest(
		@NotNull @Min(1) @Max(7) Integer dayOfWeek,
		@NotNull LocalTime startTime,
		@NotNull @Min(1) Integer durationSeconds,
		@NotNull Boolean enabled) {
}
