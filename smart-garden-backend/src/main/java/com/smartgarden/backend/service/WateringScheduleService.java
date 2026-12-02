package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WateringScheduleService {

	List<ScheduleResponse> list(Long zoneId);

	List<ScheduleResponse> create(Long zoneId, CreateScheduleRequest request);

	ScheduleResponse update(Long zoneId, Long id, UpdateScheduleRequest request);

	ScheduleResponse setEnabled(Long zoneId, Long id, boolean enabled);

	int setAllEnabled(Long zoneId, boolean enabled);

	void delete(Long zoneId, Long id);

	void deleteAll(Long zoneId);

	Optional<NextWateringResponse> findNext(Long zoneId);

	NextWateringResponse skipNext(Long zoneId);

	void clearSkip(Long zoneId, Long scheduleId, LocalDate date);

	void triggerDueSchedules();
}
