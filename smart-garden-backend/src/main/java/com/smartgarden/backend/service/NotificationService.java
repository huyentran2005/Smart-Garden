package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.NotificationResponse;

import java.util.List;

public interface NotificationService {

	void notifyWaterEmpty();

	void notifySoilMoistureLow();

	void notifyDeviceError(String message);

	List<NotificationResponse> list(boolean unreadOnly);

	NotificationResponse markRead(Long id);

	int markAllRead();
}
