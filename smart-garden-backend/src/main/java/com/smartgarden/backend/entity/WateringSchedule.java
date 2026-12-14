package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "watering_schedule")
public class WateringSchedule {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "device_id", length = 32)
	private String deviceId;

	@Column(name = "archived_garden_id")
	private Long archivedGardenId;

	@Column(name = "day_of_week", nullable = false)
	private Integer dayOfWeek;

	@Column(name = "start_time", nullable = false)
	private LocalTime startTime;

	@Column(name = "duration_seconds", nullable = false)
	private Integer durationSeconds;

	@Column(name = "enabled", nullable = false)
	private boolean enabled = true;

	@Column(name = "last_triggered_on")
	private LocalDate lastTriggeredOn;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected WateringSchedule() {
	}

	public WateringSchedule(String deviceId, Integer dayOfWeek, LocalTime startTime, Integer durationSeconds,
			boolean enabled, Instant now) {
		this.deviceId = deviceId;
		this.dayOfWeek = dayOfWeek;
		this.startTime = startTime;
		this.durationSeconds = durationSeconds;
		this.enabled = enabled;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void update(Integer dayOfWeek, LocalTime startTime, Integer durationSeconds,
			boolean enabled, Instant now) {
		boolean moved = !this.dayOfWeek.equals(dayOfWeek) || !this.startTime.equals(startTime);
		this.dayOfWeek = dayOfWeek;
		this.startTime = startTime;
		this.durationSeconds = durationSeconds;
		this.enabled = enabled;
		this.updatedAt = now;
		if (moved) {
			this.lastTriggeredOn = null;
		}
	}

	public Long getId() { return id; }
	public String getDeviceId() { return deviceId; }
	public Integer getDayOfWeek() { return dayOfWeek; }
	public LocalTime getStartTime() { return startTime; }
	public Integer getDurationSeconds() { return durationSeconds; }
	public boolean isEnabled() { return enabled; }
	public LocalDate getLastTriggeredOn() { return lastTriggeredOn; }
	public Instant getCreatedAt() { return createdAt; }
	public Instant getUpdatedAt() { return updatedAt; }
}
