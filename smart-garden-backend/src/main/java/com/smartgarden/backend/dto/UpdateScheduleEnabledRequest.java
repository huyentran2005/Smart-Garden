package com.smartgarden.backend.dto;

import jakarta.validation.constraints.NotNull;

public record UpdateScheduleEnabledRequest(@NotNull Boolean enabled) {
}
