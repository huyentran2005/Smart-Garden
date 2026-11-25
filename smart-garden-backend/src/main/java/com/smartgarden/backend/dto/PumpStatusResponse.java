package com.smartgarden.backend.dto;

public record PumpStatusResponse(
		boolean deviceReachable,
		Boolean pumpRunning,
		Boolean waterAvailable,
		String mode,
		ActiveRunResponse activeRun,
		String message) {
}
