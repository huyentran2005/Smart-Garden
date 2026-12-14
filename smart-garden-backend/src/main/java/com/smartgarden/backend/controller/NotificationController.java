package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.NotificationResponse;
import com.smartgarden.backend.service.NotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/notifications", "/api/devices/{deviceId}/notifications"})
public class NotificationController {

	private final NotificationService notificationService;

	public NotificationController(NotificationService notificationService) {
		this.notificationService = notificationService;
	}

	@GetMapping
	public List<NotificationResponse> list(@PathVariable(required = false) String deviceId,
			@RequestParam(defaultValue = "false") boolean unreadOnly) {
		return notificationService.list(deviceId, unreadOnly);
	}

	@PostMapping("/{id}/read")
	public NotificationResponse markRead(@PathVariable(required = false) String deviceId, @PathVariable Long id) {
		return notificationService.markRead(deviceId, id);
	}

	@PostMapping("/read-all")
	public Map<String, Integer> markAllRead(@PathVariable(required = false) String deviceId) {
		return Map.of("updated", notificationService.markAllRead(deviceId));
	}
}
