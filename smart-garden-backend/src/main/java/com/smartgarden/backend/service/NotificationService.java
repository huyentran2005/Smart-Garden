package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.NotificationResponse;

import java.util.List;

public interface NotificationService {

	void notifyWaterEmpty(String deviceId);

	void notifyDeviceError(String deviceId, String message);

	List<NotificationResponse> list(String deviceId, boolean unreadOnly);

	NotificationResponse markRead(String deviceId, Long id);

	int markAllRead(String deviceId);
}
