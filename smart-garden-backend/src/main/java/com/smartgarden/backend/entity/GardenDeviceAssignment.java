package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.time.Instant;

@Entity
@Getter
public class GardenDeviceAssignment {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@Column(nullable = false)
	private Long gardenId;
	@Column(nullable = false, length = 32)
	private String deviceId;
	@Column(nullable = false)
	private Instant startedAt;
	private Instant endedAt;

	protected GardenDeviceAssignment() {}

	public GardenDeviceAssignment(Long gardenId, String deviceId, Instant startedAt) {
		this.gardenId = gardenId;
		this.deviceId = deviceId;
		this.startedAt = startedAt;
	}

	public void end(Instant endedAt) {
		this.endedAt = endedAt;
	}
}
