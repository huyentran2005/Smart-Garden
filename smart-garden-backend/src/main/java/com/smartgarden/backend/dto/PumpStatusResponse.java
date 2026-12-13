package com.smartgarden.backend.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

public record PumpStatusResponse(
		String deviceId,
		boolean deviceReachable,
		Boolean pumpRunning,
		Boolean waterAvailable,
		String mode,
		String stopReason,
		Integer remainingSeconds,
		Instant lastStatusReceivedAt,
		ActiveRunResponse activeRun,
		String message) {
	@JsonProperty("pump")
	public Boolean pump() {
		return deviceReachable ? pumpRunning : null;
	}
}
