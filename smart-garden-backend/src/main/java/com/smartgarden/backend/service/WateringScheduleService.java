package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WateringScheduleService {

	List<ScheduleResponse> list(String deviceId);

	List<ScheduleResponse> create(String deviceId, CreateScheduleRequest request);

	String ownedDeviceForSchedule(Long scheduleId, Long ownerId);

	ScheduleResponse update(String deviceId, Long id, UpdateScheduleRequest request);

	ScheduleResponse setEnabled(String deviceId, Long id, boolean enabled);

	int setAllEnabled(String deviceId, boolean enabled);

	void delete(String deviceId, Long id);

	void deleteAll(String deviceId);

	Optional<NextWateringResponse> findNext(String deviceId);

	NextWateringResponse skipNext(String deviceId);

	void clearSkip(String deviceId, Long scheduleId, LocalDate date);

	void triggerDueSchedules();
}
