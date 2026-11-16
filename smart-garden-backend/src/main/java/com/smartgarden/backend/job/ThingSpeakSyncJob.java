package com.smartgarden.backend.job;

import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.service.ThingSpeakService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ThingSpeakSyncJob {

    private static final Logger log = LoggerFactory.getLogger(ThingSpeakSyncJob.class);

    private final ThingSpeakService thingSpeakService;

    public ThingSpeakSyncJob(ThingSpeakService thingSpeakService) {
        this.thingSpeakService = thingSpeakService;
    }

    @Scheduled(fixedDelayString = "${thingspeak.poll-interval-ms:30000}", initialDelay = 5000)
    public void sync() {
        try {
            List<SensorReading> saved = thingSpeakService.fetchAndPersistLatestReadings();
            if (!saved.isEmpty()) {
                log.info("Synced {} new readings from ThingSpeak", saved.size());
            }
        } catch (Exception e) {
            log.warn("ThingSpeak sync failed: {}", e.getMessage());
        }
    }
}