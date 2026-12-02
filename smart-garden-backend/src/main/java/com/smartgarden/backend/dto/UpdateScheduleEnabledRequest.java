package com.smartgarden.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record UpdateScheduleEnabledRequest(
		@NotNull @Positive Long zoneId,
		@NotNull @Positive Long scheduleId,
		@NotNull Boolean enabled) {
}
