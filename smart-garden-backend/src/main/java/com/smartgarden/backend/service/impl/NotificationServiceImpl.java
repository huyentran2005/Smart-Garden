package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.NotificationResponse;
import com.smartgarden.backend.entity.Notification;
import com.smartgarden.backend.entity.NotificationType;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.NotificationRepository;
import com.smartgarden.backend.service.NotificationService;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationServiceImpl(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @Override
    public void notifyWaterEmpty(Zone zone) {
        create(zone, NotificationType.WATER_EMPTY, "Đã hết nước, cần bổ sung nước vào bể.");
    }

    @Override
    public void notifyDeviceError(Zone zone, String message) {
        create(zone, NotificationType.DEVICE_ERROR, message);
    }

    @Override
    public void notifyScheduleMissed(Zone zone, Long scheduleId) {
        create(zone, NotificationType.SCHEDULE_MISSED,
                "Đã bỏ lỡ lượt tưới theo lịch #" + scheduleId + " vì không kết nối được ESP32.");
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationResponse> list(Long userId, Long zoneId, boolean unreadOnly) {
        return notifications.listForUser(userId, zoneId, unreadOnly, Limit.of(50)).stream()
                .map(this::toResponse).toList();
    }

    @Override
    @Transactional
    public NotificationResponse markRead(Long userId, Long id) {
        Notification notification = notifications.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo."));
        notification.markRead(clock.instant());
        return toResponse(notification);
    }

    @Override
    public int markAllRead(Long userId) {
        return notifications.markAllRead(userId, clock.instant());
    }

    private void create(Zone zone, NotificationType type, String message) {
        notifications.insertUnread(zone.getOwnerId(), zone.getId(), type.name(),
                message.substring(0, Math.min(255, message.length())), clock.instant());
    }

    private NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(n.getId(), n.getZoneId(), n.getType(), n.getMessage(),
                n.getCreatedAt(), n.getReadAt() != null);
    }
}
