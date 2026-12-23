package com.smartgarden.backend.job;

import com.smartgarden.backend.repository.SensorReadingRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SensorReadingRetentionJobTests {
	@Test
	void usesCutoffExactly31DaysBeforeCurrentTime() {
		var readings = mock(SensorReadingRepository.class);
		var clock = Clock.fixed(Instant.parse("2026-12-24T20:00:00Z"), ZoneOffset.UTC);

		new SensorReadingRetentionJob(readings, clock).removeExpiredReadings();

		verify(readings).deleteRecordedBefore(Instant.parse("2026-11-23T20:00:00Z"));
	}
}
