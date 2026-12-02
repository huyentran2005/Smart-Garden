package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.entity.Zone;
import com.smartgarden.backend.dto.WateringStatisticsResponse;

import java.time.LocalDate;
import java.util.List;

public interface WateringStatisticsService {

	WateringStatisticsResponse getStatistics(Zone gardenZone, LocalDate from, LocalDate to);

	List<WateringRunResponse> getHistory(Zone gardenZone, LocalDate from, LocalDate to, boolean includeAttempts);
}
