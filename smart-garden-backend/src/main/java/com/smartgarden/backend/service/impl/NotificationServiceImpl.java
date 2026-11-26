package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.NotificationResponse;
import com.smartgarden.backend.entity.Notification;
import com.smartgarden.backend.entity.NotificationType;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.NotificationRepository;
import com.smartgarden.backend.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class NotificationServiceImpl implements NotificationService {

	static final String WATER_EMPTY_MESSAGE = "Đã hết nước, cần bổ sung nước vào bể.";

	private final NotificationRepository notificationRepository;
	private final Clock clock;

	public NotificationServiceImpl(NotificationRepository notificationRepository, Clock clock) {
		this.notificationRepository = notificationRepository;
		this.clock = clock;
	}

	@Override
	public void notifyWaterEmpty() {
		create(NotificationType.WATER_EMPTY, WATER_EMPTY_MESSAGE);
	}

	@Override
	public void notifySoilMoistureLow() {
		create(NotificationType.SOIL_MOISTURE_LOW, "Độ ẩm đất đang thấp. Bạn nên tưới cây.");
	}

	@Override
	public void notifyDeviceError(String message) {
		create(NotificationType.DEVICE_ERROR, message);
	}

	@Override
	@Transactional(readOnly = true)
	public List<NotificationResponse> list(boolean unreadOnly) {
		List<Notification> notifications = unreadOnly
				? notificationRepository.findTop50ByReadAtIsNullOrderByCreatedAtDesc()
				: notificationRepository.findTop50ByOrderByCreatedAtDesc();
		return notifications.stream().map(this::toResponse).toList();
	}

	@Override
	@Transactional
	public NotificationResponse markRead(Long id) {
		Notification notification = notificationRepository.findById(id)
				.orElseThrow(() -> new ApiException(
						HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo"));
		notification.markRead(clock.instant());
		return toResponse(notificationRepository.save(notification));
	}

	@Override
	public int markAllRead() {
		return notificationRepository.markAllRead(clock.instant());
	}

	private void create(NotificationType type, String message) {
		if (notificationRepository.existsByTypeAndReadAtIsNull(type)) {
			return;
		}
		notificationRepository.save(new Notification(type, message, clock.instant()));
	}

	private NotificationResponse toResponse(Notification n) {
		return new NotificationResponse(
				n.getId(), n.getType(), n.getMessage(), n.getCreatedAt(), n.getReadAt() != null);
	}
}
