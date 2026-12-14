package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;

@Entity
@Table(name = "watering_log")
public class WateringLog {

	private static final int MESSAGE_MAX_LENGTH = 255;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "device_id", length = 32)
	private String deviceId;

	@Column(name = "command_id", length = 36)
	private String commandId;

	@Enumerated(EnumType.STRING)
	@Column(name = "source", nullable = false, length = 20)
	private WateringSource source;

	@Column(name = "schedule_id")
	private Long scheduleId;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private WateringStatus status;

	@Column(name = "requested_duration_seconds")
	private Integer requestedDurationSeconds;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(name = "actual_duration_seconds")
	private Integer actualDurationSeconds;

	@Enumerated(EnumType.STRING)
	@Column(name = "stop_reason", length = 30)
	private StopReason stopReason;

	@Column(name = "message", length = MESSAGE_MAX_LENGTH)
	private String message;

	protected WateringLog() {
	}

	public static WateringLog running(String deviceId, String commandId, WateringSource source,
			Long scheduleId, Integer requestedDurationSeconds, Instant startedAt) {
		WateringLog log = new WateringLog();
		log.deviceId = deviceId;
		log.commandId = commandId;
		log.source = source;
		log.scheduleId = scheduleId;
		log.status = WateringStatus.RUNNING;
		log.requestedDurationSeconds = requestedDurationSeconds;
		log.startedAt = startedAt;
		return log;
	}

	public static WateringLog rejected(String deviceId, String commandId, WateringSource source, Long scheduleId,
			Integer requestedDurationSeconds, Instant at, WateringStatus status, String message) {
		WateringLog log = new WateringLog();
		log.deviceId = deviceId;
		log.commandId = commandId;
		log.source = source;
		log.scheduleId = scheduleId;
		log.requestedDurationSeconds = requestedDurationSeconds;
		log.startedAt = at;
		log.reject(status, message, at);
		return log;
	}

	public void reject(WateringStatus status, String message, Instant at) {
		this.status = status;
		this.endedAt = at;
		this.actualDurationSeconds = 0;
		setMessage(message);
	}

	public void finish(StopReason reason, Instant endedAt, String message) {
		this.status = WateringStatus.FINISHED;
		this.stopReason = reason;
		this.endedAt = endedAt;
		long seconds = Math.max(0, Duration.between(startedAt, endedAt).toSeconds());
		this.actualDurationSeconds = (int) Math.min(seconds, Integer.MAX_VALUE);
		if (message != null) {
			setMessage(message);
		}
	}

	public void setMessage(String message) {
		if (message != null && message.length() > MESSAGE_MAX_LENGTH) {
			message = message.substring(0, MESSAGE_MAX_LENGTH);
		}
		this.message = message;
	}

	public Long getId() { return id; }
	public String getDeviceId() { return deviceId; }
	public WateringSource getSource() { return source; }
	public Long getScheduleId() { return scheduleId; }
	public WateringStatus getStatus() { return status; }
	public Integer getRequestedDurationSeconds() { return requestedDurationSeconds; }
	public Instant getStartedAt() { return startedAt; }
	public Instant getEndedAt() { return endedAt; }
	public Integer getActualDurationSeconds() { return actualDurationSeconds; }
	public StopReason getStopReason() { return stopReason; }
	public String getMessage() { return message; }

	public long durationAt(Instant now) {
		if (status != WateringStatus.RUNNING && status != WateringStatus.FINISHED) return 0;
		return Math.max(0, Duration.between(startedAt, endedAt == null ? now : endedAt).toSeconds());
	}

	public void markUnconfirmedEnd(StopReason reason, Instant observedAt, String message) {
		status = WateringStatus.FAILED;
		stopReason = reason;
		endedAt = observedAt;
		actualDurationSeconds = null;
		setMessage(message);
	}
}
