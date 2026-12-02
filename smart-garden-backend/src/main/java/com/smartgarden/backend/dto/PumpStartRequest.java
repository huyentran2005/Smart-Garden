package com.smartgarden.backend.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PumpStartRequest(@NotNull @Positive Long zoneId, @Min(1) Integer durationSeconds) {
}
