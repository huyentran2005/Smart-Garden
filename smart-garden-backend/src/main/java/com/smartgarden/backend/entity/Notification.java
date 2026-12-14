package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "notification")
public class Notification {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "device_id", length = 32)
	private String deviceId;

	@Enumerated(EnumType.STRING)
	@Column(name = "type", nullable = false, length = 30)
	private NotificationType type;

	@Column(name = "message", nullable = false, length = 255)
	private String message;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "read_at")
	private Instant readAt;

	protected Notification() {
	}

	public Notification(String deviceId, NotificationType type, String message, Instant createdAt) {
		this.deviceId = deviceId;
		this.type = type;
		this.message = message.length() > 255 ? message.substring(0, 255) : message;
		this.createdAt = createdAt;
	}

	public void markRead(Instant at) {
		if (readAt == null) {
			readAt = at;
		}
	}

	public Long getId() { return id; }
	public NotificationType getType() { return type; }
	public String getMessage() { return message; }
	public Instant getCreatedAt() { return createdAt; }
	public Instant getReadAt() { return readAt; }
}
