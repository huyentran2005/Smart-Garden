package com.smartgarden.backend.dto;

import com.smartgarden.backend.entity.DeviceCommand;
import com.smartgarden.backend.entity.DeviceCommand.State;

import java.time.Instant;

public record DeviceCommandResponse(String deviceId, String commandId, String action, Integer durationSeconds,
		State state, Instant createdAt, Instant expiresAt, int attempts, Instant acknowledgedAt,
		String code, String message, Boolean pump, Boolean waterAvailable, String mode) {
	public static DeviceCommandResponse from(DeviceCommand command) {
		return new DeviceCommandResponse(command.getDeviceId(), command.getCommandId(), command.getAction().wireName(),
				command.getDurationSeconds(), command.getState(), command.getCreatedAt(), command.getExpiresAt(),
				command.getAttempts(), command.getAcknowledgedAt(), command.getCode(), command.getMessage(),
				command.getAckPump(), command.getAckWater(), command.getAckMode());
	}
}
