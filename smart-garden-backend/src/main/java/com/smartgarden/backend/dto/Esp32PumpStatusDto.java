package com.smartgarden.backend.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record Esp32PumpStatusDto(
		Boolean pump,
		Boolean waterAvailable,
		String mode,
		String message,
		String error) {
}
