package com.smartgarden.backend.service;

import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.ZoneRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class ZoneAccessService {

    private final ZoneRepository zones;
    private final DeviceRepository devices;

    public ZoneAccessService(ZoneRepository zones, DeviceRepository devices) {
        this.zones = zones;
        this.devices = devices;
    }

    public Zone requireOwnedZone(Long zoneId, Long userId) {
        return zones.findByIdAndOwnerId(zoneId, userId).orElseThrow(ZoneAccessService::zoneNotFound);
    }

    public Zone lockOwnedZone(Long zoneId, Long userId) {
        return zones.lockOwned(zoneId, userId).orElseThrow(ZoneAccessService::zoneNotFound);
    }

    public Device requireOwnedDevice(Long deviceId, Long userId) {
        return devices.findByIdAndOwnerId(deviceId, userId).orElseThrow(ZoneAccessService::deviceNotFound);
    }

    public Device lockOwnedDevice(Long deviceId, Long userId) {
        return devices.lockOwned(deviceId, userId).orElseThrow(ZoneAccessService::deviceNotFound);
    }

    public static ApiException zoneNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ZONE_NOT_FOUND", "Không tìm thấy khu đất.");
    }

    public static ApiException deviceNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "DEVICE_NOT_FOUND", "Không tìm thấy ESP32.");
    }
}
