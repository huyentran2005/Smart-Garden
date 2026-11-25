package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

@Entity
@Table(name = "watering_schedule_skip")
public class WateringScheduleSkip {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "schedule_id", nullable = false)
	private Long scheduleId;

	@Column(name = "skip_date", nullable = false)
	private LocalDate skipDate;

	protected WateringScheduleSkip() {
	}

	public WateringScheduleSkip(Long scheduleId, LocalDate skipDate) {
		this.scheduleId = scheduleId;
		this.skipDate = skipDate;
	}

	public Long getId() { return id; }
	public Long getScheduleId() { return scheduleId; }
	public LocalDate getSkipDate() { return skipDate; }
}
