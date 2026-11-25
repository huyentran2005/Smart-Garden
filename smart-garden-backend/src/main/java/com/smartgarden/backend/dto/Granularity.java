package com.smartgarden.backend.dto;

public enum Granularity {
	HOUR("hour"),
	DAY("day");

	private final String unit;

	Granularity(String unit) {
		this.unit = unit;
	}

	public String unit() {
		return unit;
	}
}
