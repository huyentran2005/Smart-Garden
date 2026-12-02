package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.entity.WateringSchedule;
import com.smartgarden.backend.entity.Zone;

public interface PumpControlService {

	PumpStatusResponse getStatus(Zone zone);

	PumpStatusResponse startManual(Zone zone, Integer durationSeconds);

	PumpStatusResponse stopManual(Zone zone);

	PumpStatusResponse setAutomatic(Zone zone);

	void startScheduled(WateringSchedule schedule);

	void recordScheduleSkipped(WateringSchedule schedule, String reason);

	void monitorActiveRun();
}
