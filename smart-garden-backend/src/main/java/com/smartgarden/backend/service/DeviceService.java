package com.smartgarden.backend.service;

import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.repository.ZoneRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class DeviceService {

    public static final String HARDWARE_ID_PATTERN = "ESP32-[0-9A-F]{12}";

    private final DeviceRepository devices;
    private final ZoneRepository zones;
    private final SensorReadingRepository readings;
    private final ZoneAccessService access;
    private final Clock clock;
    private final long onlineSeconds;
    private final SecretKeySpec claimKey;

    public DeviceService(DeviceRepository devices, ZoneRepository zones, SensorReadingRepository readings,
            ZoneAccessService access, Clock clock, @Value("${devices.claim-secret}") String claimSecret,
            @Value("${devices.online-seconds}") long onlineSeconds) {
        if (claimSecret.isBlank()) {
            throw new IllegalArgumentException("CLAIM_SECRET is required");
        }
        this.devices = devices;
        this.zones = zones;
        this.readings = readings;
        this.access = access;
        this.clock = clock;
        this.onlineSeconds = onlineSeconds;
        this.claimKey = new SecretKeySpec(claimSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> list(Long userId) {
        var assignments = zones.findAllByOwnerIdOrderById(userId).stream()
                .collect(Collectors.toMap(Zone::getDeviceId, Function.identity()));
        return devices.findAllByOwnerIdOrderById(userId).stream()
                .map(device -> toResponse(device, assignments.get(device.getId()))).toList();
    }

    @Transactional
    public DeviceResponse claim(Long userId, String hardwareId, String claimCode, String displayName) {
        Device device = devices.lockByHardwareId(hardwareId).orElseThrow(ZoneAccessService::deviceNotFound);
        if (device.getOwnerId() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "DEVICE_ALREADY_CLAIMED", "ESP32 đã được nhận.");
        }
        byte[] submitted = claimCode.toUpperCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(expectedClaimCode(hardwareId), submitted)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_CLAIM_CODE", "Mã nhận ESP32 không đúng.");
        }
        device.claim(userId, displayName.strip(), clock.instant());
        return toResponse(device, null);
    }

    @Transactional
    public DeviceResponse rename(Long userId, Long deviceId, String displayName) {
        Device device = access.lockOwnedDevice(deviceId, userId);
        device.rename(displayName.strip());
        return toResponse(device, zones.findByDeviceId(deviceId).orElse(null));
    }

    @Transactional
    public void unclaim(Long userId, Long deviceId) {
        Device device = access.lockOwnedDevice(deviceId, userId);
        if (zones.existsByDeviceId(deviceId)) {
            throw new ApiException(HttpStatus.CONFLICT, "DEVICE_IN_USE", "ESP32 đang được gắn với một khu đất.");
        }
        readings.deleteForDevice(deviceId);
        device.unclaim();
    }

    private byte[] expectedClaimCode(String hardwareId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(claimKey);
            byte[] digest = mac.doFinal(hardwareId.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().withUpperCase().formatHex(digest, 0, 4).getBytes(StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot compute claim code", e);
        }
    }

    private DeviceResponse toResponse(Device device, Zone zone) {
        ZoneReference assignment = zone == null ? null : new ZoneReference(zone.getId(), zone.getName());
        return new DeviceResponse(device.getId(), device.getHardwareId(), device.getDisplayName(),
                DeviceNetwork.isOnline(device, clock.instant(), onlineSeconds), device.getLastSeenAt(), assignment);
    }

    public record ZoneReference(Long id, String name) {}
    public record DeviceResponse(Long id, String hardwareId, String displayName, boolean online,
            Instant lastSeenAt, ZoneReference zone) {}
}
