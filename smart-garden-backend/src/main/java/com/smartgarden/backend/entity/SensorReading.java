package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "sensor_reading")
public class SensorReading {

	@Id
	@Column(name = "entry_id", nullable = false)
	private Long entryId;

	@Column(name = "recorded_at", nullable = false)
	private Instant recordedAt;

	@Column(name = "temp")
	private Double temperature;

	@Column(name = "air_humidity")
	private Double airHumidity;

	@Column(name = "soil")
	private Double soil;

	@Column(name = "light")
	private Double light;

	@Column(name = "pump_status")
	private Short pumpStatus;

	protected SensorReading() {
	}

	public SensorReading(Long entryId, Instant recordedAt, Double temperature,
			Double airHumidity, Double soil, Double light, Short pumpStatus) {
		this.entryId = entryId;
		this.recordedAt = recordedAt;
		this.temperature = temperature;
		this.airHumidity = airHumidity;
		this.soil = soil;
		this.light = light;
		this.pumpStatus = pumpStatus;
	}

	public Long getEntryId() { return entryId; }
	public Instant getRecordedAt() { return recordedAt; }
	public Double getTemperature() { return temperature; }
	public Double getAirHumidity() { return airHumidity; }
	public Double getSoil() { return soil; }
	public Double getLight() { return light; }
	public Short getPumpStatus() { return pumpStatus; }
}
