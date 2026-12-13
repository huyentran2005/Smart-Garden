package com.smartgarden.backend.dto;

import com.smartgarden.backend.entity.SensorReading;

import java.time.Instant;

public record LatestSensorReadingResponse(
		Instant recordedAt,
		Double temperature,
		Double airHumidity,
		Double soil,
		Double light,
		Short pumpStatus,
		Short waterStatus) {
	public static LatestSensorReadingResponse from(SensorReading reading) {
		return new LatestSensorReadingResponse(reading.getRecordedAt(), reading.getTemperature(),
				reading.getAirHumidity(), reading.getSoil(), reading.getLight(),
				reading.getPumpStatus(), reading.getWaterStatus());
	}
}
