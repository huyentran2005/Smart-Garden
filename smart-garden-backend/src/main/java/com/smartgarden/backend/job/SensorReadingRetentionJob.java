package com.smartgarden.backend.job;

import com.smartgarden.backend.repository.SensorReadingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class SensorReadingRetentionJob {
	private static final Logger log = LoggerFactory.getLogger(SensorReadingRetentionJob.class);
	private static final Duration RETENTION = Duration.ofDays(31);

	private final SensorReadingRepository readings;
	private final Clock clock;

	public SensorReadingRetentionJob(SensorReadingRepository readings, Clock clock) {
		this.readings = readings;
		this.clock = clock;
	}

	@Scheduled(cron = "${sensor-reading.retention-cron}", zone = "${app.timezone}")
	public void removeExpiredReadings() {
		Instant cutoff = clock.instant().minus(RETENTION);
		int deleted = readings.deleteRecordedBefore(cutoff);
		log.info("Sensor reading retention removed {} rows recorded before {}", deleted, cutoff);
	}
}
