package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.entity.WateringSchedule;

public interface PumpControlService {

	PumpStatusResponse getStatus();

	PumpStatusResponse startManual(Integer durationSeconds);

	PumpStatusResponse stopManual();

	PumpStatusResponse setAutomatic();

	void startScheduled(WateringSchedule schedule);

	void recordScheduleSkipped(WateringSchedule schedule, String reason);

	void monitorActiveRun();
}
