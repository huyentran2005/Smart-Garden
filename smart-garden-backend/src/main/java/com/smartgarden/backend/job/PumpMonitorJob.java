package com.smartgarden.backend.job;

import com.smartgarden.backend.service.PumpControlService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PumpMonitorJob {

	private static final Logger log = LoggerFactory.getLogger(PumpMonitorJob.class);

	private final PumpControlService pumpControlService;

	public PumpMonitorJob(PumpControlService pumpControlService) {
		this.pumpControlService = pumpControlService;
	}

	@Scheduled(fixedDelayString = "${pump.monitor-interval-ms:2000}", initialDelay = 10000)
	public void monitor() {
		try {
			pumpControlService.monitorActiveRun();
		} catch (Exception e) {
			log.warn("Pump monitor failed: {}", e.getMessage());
		}
	}
}
