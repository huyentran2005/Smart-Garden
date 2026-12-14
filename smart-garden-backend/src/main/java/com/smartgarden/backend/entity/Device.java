package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;

@Entity
@Table(name = "device")
@Getter
public class Device {

	@Id
	@Column(length = 32)
	private String deviceId;
	@Column(nullable = false, length = 100)
	private String displayName;
	@Column(nullable = false)
	private Instant createdAt;
	@Column(name = "owner_id")
	private Long ownerId;
	private boolean online;
	@Column(length = 36)
	private String mqttSession;
	private Instant lastStatusReceivedAt;
	private Boolean pump;
	private Boolean water;
	@Column(length = 20)
	private String mode;
	@Column(length = 30)
	private String stopReason;
	private Integer remainingSeconds;

	protected Device() {}

	public Device(String deviceId, String displayName, Instant createdAt) {
		this.deviceId = deviceId;
		this.displayName = displayName;
		this.createdAt = createdAt;
	}

	public void observe(String session, Instant receivedAt, boolean online, Boolean pump, Boolean water,
			String mode, String stopReason, Integer remainingSeconds) {
		this.mqttSession = session;
		this.lastStatusReceivedAt = receivedAt;
		this.online = online;
		if (online) {
			this.pump = pump;
			this.water = water;
			this.mode = mode;
			this.stopReason = stopReason;
			this.remainingSeconds = remainingSeconds;
		}
	}
}
