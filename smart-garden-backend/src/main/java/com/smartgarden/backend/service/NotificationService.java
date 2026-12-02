package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.NotificationResponse;
import com.smartgarden.backend.entity.Zone;

import java.util.List;

public interface NotificationService {

    void notifyWaterEmpty(Zone zone);

    void notifyDeviceError(Zone zone, String message);

    void notifyScheduleMissed(Zone zone, Long scheduleId);

    List<NotificationResponse> list(Long userId, Long zoneId, boolean unreadOnly);

    NotificationResponse markRead(Long userId, Long id);

    int markAllRead(Long userId);
}
