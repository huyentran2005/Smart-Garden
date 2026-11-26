package com.smartgarden.backend.job;

import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.service.NotificationService;
import com.smartgarden.backend.service.ThingSpeakService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

@Component
public class ThingSpeakSyncJob {

    private static final Logger log = LoggerFactory.getLogger(ThingSpeakSyncJob.class);

    private final ThingSpeakService thingSpeakService;
    private final NotificationService notificationService;
    private final double lowSoilMoisturePercent;

    public ThingSpeakSyncJob(
            ThingSpeakService thingSpeakService,
            NotificationService notificationService,
            @Value("${notifications.soil-moisture-low-percent}") double lowSoilMoisturePercent) {
        this.thingSpeakService = thingSpeakService;
        this.notificationService = notificationService;
        this.lowSoilMoisturePercent = lowSoilMoisturePercent;
    }

    @Scheduled(fixedDelayString = "${thingspeak.poll-interval-ms:30000}", initialDelay = 5000)
    public void sync() {
        List<SensorReading> saved;
        try {
            saved = thingSpeakService.fetchAndPersistLatestReadings();
        } catch (Exception e) {
            log.warn("ThingSpeak sync failed: {}", e.getMessage());
            return;
        }
        if (saved.isEmpty()) {
            return;
        }

        log.info("Synced {} new readings from ThingSpeak", saved.size());
        SensorReading latest = saved.stream()
                .max(Comparator.comparing(SensorReading::getRecordedAt).thenComparing(SensorReading::getEntryId))
                .orElseThrow();
        Double soil = latest.getSoil();
        if (soil != null && soil >= 0 && soil < lowSoilMoisturePercent) {
            notificationService.notifySoilMoistureLow();
        }
    }
}
