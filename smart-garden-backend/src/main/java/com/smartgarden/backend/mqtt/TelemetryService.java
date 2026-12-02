package com.smartgarden.backend.mqtt;

import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.SensorReadingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class TelemetryService {

    private final DeviceRepository devices;
    private final SensorReadingRepository readings;
    private final Clock clock;
    private final AtomicLong lastEntryId = new AtomicLong(System.currentTimeMillis() * 1000);

    public TelemetryService(DeviceRepository devices, SensorReadingRepository readings, Clock clock) {
        this.devices = devices;
        this.readings = readings;
        this.clock = clock;
    }

    @Transactional
    public void ingest(String hardwareId, String ip, Sample sample) {
        Instant now = clock.instant();
        devices.recordSeen(hardwareId, ip, now);
        var device = devices.lockByHardwareId(hardwareId).orElseThrow();
        if (device.getOwnerId() != null) {
            readings.save(new SensorReading(device.getId(), lastEntryId.incrementAndGet(), now,
                    sample.temperature(), sample.airHumidity(), sample.soil(), sample.light(),
                    sample.pump(), sample.water()));
        }
    }

    public record Sample(double temperature, double airHumidity, double soil, double light, short pump, short water) {}
}
