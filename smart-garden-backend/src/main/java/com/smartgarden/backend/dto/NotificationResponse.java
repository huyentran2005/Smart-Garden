package com.smartgarden.backend.dto;

import com.smartgarden.backend.entity.NotificationType;

import java.time.Instant;

public record NotificationResponse(
		Long id,
		Long zoneId,
		NotificationType type,
		String message,
		Instant createdAt,
		boolean read) {
}
