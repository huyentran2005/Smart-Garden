package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.NotificationResponse;
import com.smartgarden.backend.service.NotificationService;
import com.smartgarden.backend.service.ZoneAccessService;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notifications;
    private final ZoneAccessService access;

    public NotificationController(NotificationService notifications, ZoneAccessService access) {
        this.notifications = notifications;
        this.access = access;
    }

    @GetMapping
    public List<NotificationResponse> list(@CurrentUserId Long userId,
            @RequestParam(required = false) @Positive Long zoneId, @RequestParam(defaultValue = "false") boolean unreadOnly) {
        if (zoneId != null) {
            access.requireOwnedZone(zoneId, userId);
        }
        return notifications.list(userId, zoneId, unreadOnly);
    }

    @PostMapping("/read")
    public NotificationResponse markRead(@CurrentUserId Long userId, @RequestParam @Positive Long notificationId) {
        return notifications.markRead(userId, notificationId);
    }

    @PostMapping("/read-all")
    public Map<String, Integer> markAllRead(@CurrentUserId Long userId) {
        return Map.of("updated", notifications.markAllRead(userId));
    }
}
