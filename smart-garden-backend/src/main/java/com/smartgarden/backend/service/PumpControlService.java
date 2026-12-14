package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.dto.DeviceCommandResponse;
import com.smartgarden.backend.entity.DeviceCommand.Action;
import com.smartgarden.backend.entity.WateringSchedule;

public interface PumpControlService {

	PumpStatusResponse getStatus(String deviceId);

	DeviceCommandResponse submit(String deviceId, Action action, Integer durationSeconds);

	DeviceCommandResponse getCommand(String deviceId, String commandId);

	void startScheduled(WateringSchedule schedule);

	void recordScheduleSkipped(WateringSchedule schedule, String reason);

	void monitorActiveRun();
}
