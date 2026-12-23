package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.NotificationResponse;
import com.smartgarden.backend.entity.Notification;
import com.smartgarden.backend.entity.NotificationType;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.NotificationRepository;
import com.smartgarden.backend.realtime.DashboardUpdate;
import com.smartgarden.backend.service.NotificationService;
import com.smartgarden.backend.service.DeviceRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class NotificationServiceImpl implements NotificationService {

	static final String WATER_EMPTY_MESSAGE = "Đã hết nước, cần bổ sung nước vào bể.";

	private final NotificationRepository notificationRepository;
	private final Clock clock;
	private final DeviceRegistry registry;
	private final ApplicationEventPublisher events;

	public NotificationServiceImpl(NotificationRepository notificationRepository, Clock clock, DeviceRegistry registry,
			ApplicationEventPublisher events) {
		this.notificationRepository = notificationRepository;
		this.clock = clock;
		this.registry = registry;
		this.events = events;
	}

	@Override
	@Transactional
	public void notifyWaterEmpty(String deviceId) {
		create(deviceId, NotificationType.WATER_EMPTY, WATER_EMPTY_MESSAGE);
	}

	@Override
	@Transactional
	public void notifyDeviceError(String deviceId, String message) {
		create(deviceId, NotificationType.DEVICE_ERROR, message);
	}

	@Override
	@Transactional(readOnly = true)
	public List<NotificationResponse> list(String deviceId, boolean unreadOnly) {
		String target = registry.scope(deviceId);
		List<Notification> notifications = unreadOnly
				? notificationRepository.findTop50ByDeviceIdAndReadAtIsNullOrderByCreatedAtDesc(target)
				: notificationRepository.findTop50ByDeviceIdOrderByCreatedAtDesc(target);
		return notifications.stream().map(this::toResponse).toList();
	}

	@Override
	@Transactional
	public NotificationResponse markRead(String deviceId, Long id) {
		String target = registry.scope(deviceId);
		Notification notification = notificationRepository.findByIdAndDeviceId(id, target)
				.orElseThrow(() -> new ApiException(
						HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo"));
		notification.markRead(clock.instant());
		NotificationResponse saved = toResponse(notificationRepository.save(notification));
		events.publishEvent(DashboardUpdate.notifications(target));
		return saved;
	}

	@Override
	@Transactional
	public int markAllRead(String deviceId) {
		String target = registry.scope(deviceId);
		int updated = notificationRepository.markAllRead(target, clock.instant());
		if (updated > 0) events.publishEvent(DashboardUpdate.notifications(target));
		return updated;
	}

	private void create(String deviceId, NotificationType type, String message) {
		if (notificationRepository.existsByDeviceIdAndTypeAndReadAtIsNull(deviceId, type)) {
			return;
		}
		notificationRepository.save(new Notification(deviceId, type, message, clock.instant()));
		events.publishEvent(DashboardUpdate.notifications(deviceId));
	}

	private NotificationResponse toResponse(Notification n) {
		return new NotificationResponse(
				n.getId(), n.getType(), n.getMessage(), n.getCreatedAt(), n.getReadAt() != null);
	}
}
