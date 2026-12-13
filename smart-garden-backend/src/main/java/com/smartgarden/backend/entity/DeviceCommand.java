package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;

@Entity
@Table(name = "device_command")
@Getter
public class DeviceCommand {

	public enum Action {
		ON("pump_on"), OFF("pump_off"), AUTO("pump_auto");

		private final String wireName;

		Action(String wireName) {
			this.wireName = wireName;
		}

		public String wireName() {
			return wireName;
		}
	}

	public enum State {
		PENDING, PUBLISHED, ACCEPTED, REJECTED, EXPIRED, TIMEOUT_UNKNOWN, INTERRUPTED_UNKNOWN, SUPERSEDED
	}

	@Id
	@Column(length = 36)
	private String commandId;
	@Column(nullable = false, length = 32)
	private String deviceId;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Action action;
	private Integer durationSeconds;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private WateringSource source;
	private Long scheduleId;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 25)
	private State state;
	@Column(nullable = false)
	private Instant createdAt;
	@Column(nullable = false)
	private Instant expiresAt;
	private int attempts;
	private Instant firstSentAt;
	@Column(nullable = false)
	private Instant nextAttemptAt;
	private Instant acknowledgedAt;
	@Column(length = 40)
	private String code;
	@Column(length = 255)
	private String message;
	private Boolean ackPump;
	private Boolean ackWater;
	@Column(length = 20)
	private String ackMode;

	protected DeviceCommand() {}

	public DeviceCommand(String commandId, String deviceId, Action action, Integer durationSeconds,
			WateringSource source, Long scheduleId, Instant now, Instant expiresAt) {
		this.commandId = commandId;
		this.deviceId = deviceId;
		this.action = action;
		this.durationSeconds = durationSeconds;
		this.source = source;
		this.scheduleId = scheduleId;
		this.createdAt = now;
		this.expiresAt = expiresAt;
		this.nextAttemptAt = now;
		this.state = State.PENDING;
	}

	public boolean inFlight() {
		return state == State.PENDING || state == State.PUBLISHED;
	}

	public void supersede() {
		state = State.SUPERSEDED;
		message = "A newer stop command superseded this command";
	}

	public void expire() {
		state = attempts == 0 ? State.EXPIRED : State.TIMEOUT_UNKNOWN;
		message = attempts == 0 ? "Command was never sent" : "ESP32 did not confirm the result in time";
	}

	public void reserveAttempt(Instant now, Instant retryAt) {
		attempts++;
		if (firstSentAt == null) {
			firstSentAt = now;
		}
		nextAttemptAt = retryAt;
	}

	public void published() {
		state = State.PUBLISHED;
	}

	public void defer(Instant nextAttemptAt) {
		this.nextAttemptAt = nextAttemptAt.isBefore(expiresAt) ? nextAttemptAt : expiresAt;
	}

	public void acknowledge(Instant now, boolean accepted, String code, String message,
			boolean pump, boolean water, String mode) {
		acknowledgedAt = now;
		this.code = code;
		this.message = message;
		ackPump = pump;
		ackWater = water;
		ackMode = mode;
		state = accepted ? State.ACCEPTED : "INTERRUPTED".equals(code) ? State.INTERRUPTED_UNKNOWN : State.REJECTED;
	}
}
