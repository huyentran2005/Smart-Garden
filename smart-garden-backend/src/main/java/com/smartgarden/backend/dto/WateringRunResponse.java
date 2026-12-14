package com.smartgarden.backend.dto;

import com.smartgarden.backend.entity.StopReason;
import com.smartgarden.backend.entity.WateringSource;

import java.time.Instant;

public record WateringRunResponse(
		Long logId,
		WateringSource source,
		String status,
		Instant startedAt,
		Instant endedAt,
		long durationSeconds,
		StopReason stopReason,
		Long scheduleId,
		boolean estimated,
		String message) {
}
