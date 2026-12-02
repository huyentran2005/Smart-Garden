package com.smartgarden.backend.service;

import com.smartgarden.backend.entity.WateringStatus;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.repository.ZoneRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class ZoneService {

    private final ZoneRepository zones;
    private final WateringLogRepository logs;
    private final ZoneAccessService access;
    private final ZonePumpLocks locks;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public ZoneService(ZoneRepository zones, WateringLogRepository logs, ZoneAccessService access,
            ZonePumpLocks locks, TransactionTemplate transactions, Clock clock) {
        this.zones = zones;
        this.logs = logs;
        this.access = access;
        this.locks = locks;
        this.transactions = transactions;
        this.clock = clock;
    }

    public List<ZoneResponse> list(Long userId) {
        return zones.findAllByOwnerIdOrderById(userId).stream().map(ZoneService::toResponse).toList();
    }

    @Transactional
    public ZoneResponse create(Long userId, Long deviceId, String name, Double latitude, Double longitude, String note) {
        access.lockOwnedDevice(deviceId, userId);
        if (zones.existsByDeviceId(deviceId)) {
            throw alreadyAssigned();
        }
        try {
            return toResponse(zones.saveAndFlush(new Zone(userId, deviceId, name.strip(), latitude, longitude,
                    note, clock.instant())));
        } catch (DataIntegrityViolationException e) {
            throw alreadyAssigned();
        }
    }

    public ZoneResponse get(Long userId, Long zoneId) {
        return toResponse(access.requireOwnedZone(zoneId, userId));
    }

    @Transactional
    public ZoneResponse update(Long userId, Long zoneId, String name, String note) {
        Zone zone = access.lockOwnedZone(zoneId, userId);
        zone.update(name.strip(), note);
        return toResponse(zone);
    }

    public void delete(Long userId, Long zoneId) {
        access.requireOwnedZone(zoneId, userId);
        locks.run(zoneId, () -> transactions.executeWithoutResult(status -> {
            Zone zone = access.lockOwnedZone(zoneId, userId);
            if (logs.existsByZoneIdAndStatus(zoneId, WateringStatus.RUNNING)) {
                throw new ApiException(HttpStatus.CONFLICT, "ZONE_PUMP_RUNNING",
                        "Khu đang tưới. Hãy tắt bơm trước khi xóa.");
            }
            zones.delete(zone);
        }));
    }

    private static ApiException alreadyAssigned() {
        return new ApiException(HttpStatus.CONFLICT, "DEVICE_ALREADY_ASSIGNED", "ESP32 đã được gắn với một khu đất.");
    }

    public static ZoneResponse toResponse(Zone zone) {
        return new ZoneResponse(zone.getId(), zone.getName(), zone.getDeviceId(), zone.getLatitude(),
                zone.getLongitude(), zone.getNote(), zone.getCreatedAt());
    }

    public record ZoneResponse(Long id, String name, Long deviceId, Double latitude, Double longitude,
            String note, Instant createdAt) {}
}
