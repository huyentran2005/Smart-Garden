package com.smartgarden.backend.dto;

import com.smartgarden.backend.entity.WateringSource;

import java.time.Instant;

public record ActiveRunResponse(
		Long id,
		WateringSource source,
		Instant startedAt,
		Integer requestedDurationSeconds,
		boolean untilStopped,
		Instant autoStopAt,
		long remainingSeconds) {
}
