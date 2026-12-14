package com.smartgarden.backend.dto;

import jakarta.validation.constraints.Min;

public record PumpStartRequest(@Min(1) Integer durationSeconds) {
}
