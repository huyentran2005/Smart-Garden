package com.smartgarden.backend.job;

import com.smartgarden.backend.service.WateringScheduleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class WateringScheduleJob {

	private static final Logger log = LoggerFactory.getLogger(WateringScheduleJob.class);

	private final WateringScheduleService scheduleService;

	public WateringScheduleJob(WateringScheduleService scheduleService) {
		this.scheduleService = scheduleService;
	}

	@Scheduled(fixedDelayString = "${watering.scheduler-interval-ms:10000}", initialDelay = 10000)
	public void run() {
		try {
			scheduleService.triggerDueSchedules();
		} catch (Exception e) {
			log.warn("Watering schedule job failed: {}", e.getMessage());
		}
	}
}
