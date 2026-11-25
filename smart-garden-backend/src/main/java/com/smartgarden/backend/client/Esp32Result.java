package com.smartgarden.backend.client;

import com.smartgarden.backend.dto.Esp32PumpStatusDto;

public record Esp32Result(boolean reachable, int httpStatus, Esp32PumpStatusDto body, String errorMessage) {

	public static Esp32Result unreachable(String errorMessage) {
		return new Esp32Result(false, 0, null, errorMessage);
	}

	public boolean accepted() {
		return reachable && httpStatus == 200;
	}

	public String mode() {
		return body == null ? null : body.mode();
	}

	public String deviceMessage() {
		if (body == null) {
			return errorMessage;
		}
		return body.message() != null ? body.message() : body.error();
	}
}
