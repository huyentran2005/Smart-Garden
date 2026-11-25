package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WateringScheduleService {

	List<ScheduleResponse> list();

	List<ScheduleResponse> create(CreateScheduleRequest request);

	ScheduleResponse update(Long id, UpdateScheduleRequest request);

	ScheduleResponse setEnabled(Long id, boolean enabled);

	int setAllEnabled(boolean enabled);

	void delete(Long id);

	void deleteAll();

	Optional<NextWateringResponse> findNext();

	NextWateringResponse skipNext();

	void clearSkip(Long scheduleId, LocalDate date);

	void triggerDueSchedules();
}
