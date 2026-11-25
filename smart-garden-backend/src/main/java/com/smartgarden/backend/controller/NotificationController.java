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
@RequestMapping("/api/notifications")
public class NotificationController {

	private final NotificationService notificationService;

	public NotificationController(NotificationService notificationService) {
		this.notificationService = notificationService;
	}

	@GetMapping
	public List<NotificationResponse> list(@RequestParam(defaultValue = "false") boolean unreadOnly) {
		return notificationService.list(unreadOnly);
	}

	@PostMapping("/{id}/read")
	public NotificationResponse markRead(@PathVariable Long id) {
		return notificationService.markRead(id);
	}

	@PostMapping("/read-all")
	public Map<String, Integer> markAllRead() {
		return Map.of("updated", notificationService.markAllRead());
	}
}
