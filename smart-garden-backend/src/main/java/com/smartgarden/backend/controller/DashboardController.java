package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.entity.WateringStatus;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.NotificationRepository;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.repository.ZoneRepository;
import com.smartgarden.backend.service.DeviceNetwork;
import com.smartgarden.backend.service.SensorReadingService;
import com.smartgarden.backend.service.WateringScheduleService;
import com.smartgarden.backend.service.ZoneService;
import com.smartgarden.backend.service.ZoneService.ZoneResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final ZoneRepository zones;
    private final DeviceRepository devices;
    private final SensorReadingService readings;
    private final WateringLogRepository wateringLogs;
    private final WateringScheduleService schedules;
    private final NotificationRepository notifications;
    private final Clock clock;
    private final long onlineSeconds;

    public DashboardController(ZoneRepository zones, DeviceRepository devices, SensorReadingService readings,
            WateringLogRepository wateringLogs, WateringScheduleService schedules, NotificationRepository notifications,
            Clock clock, @Value("${devices.online-seconds}") long onlineSeconds) {
        this.zones = zones;
        this.devices = devices;
        this.readings = readings;
        this.wateringLogs = wateringLogs;
        this.schedules = schedules;
        this.notifications = notifications;
        this.clock = clock;
        this.onlineSeconds = onlineSeconds;
    }

    @GetMapping("/overview")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ZoneOverview> overview(@CurrentUserId Long userId) {
        Instant now = clock.instant();
        var ownedDevices = devices.findAllByOwnerIdOrderById(userId).stream()
                .collect(Collectors.toMap(device -> device.getId(), Function.identity()));
        return zones.findAllByOwnerIdOrderById(userId).stream().map(zone -> {
            var latest = readings.findLatestReading(zone.getDeviceId()).orElse(null);
            boolean running = wateringLogs.existsByZoneIdAndStatus(zone.getId(), WateringStatus.RUNNING)
                    || (latest != null && Short.valueOf((short) 1).equals(latest.pumpStatus()));
            return new ZoneOverview(ZoneService.toResponse(zone), latest, running,
                    schedules.findNext(zone.getId()).orElse(null),
                    notifications.countByUserIdAndZoneIdAndReadAtIsNull(userId, zone.getId()),
                    DeviceNetwork.isOnline(ownedDevices.get(zone.getDeviceId()), now, onlineSeconds));
        }).toList();
    }

    public record ZoneOverview(ZoneResponse zone, LatestSensorReadingResponse latestReading, boolean pumpRunning,
            NextWateringResponse nextWatering, long unreadNotifications, boolean online) {}
}
