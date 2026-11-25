package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.dto.WateringStatisticsResponse;

import java.time.LocalDate;
import java.util.List;

public interface WateringStatisticsService {

	WateringStatisticsResponse getStatistics(LocalDate from, LocalDate to);

	List<WateringRunResponse> getHistory(LocalDate from, LocalDate to, boolean includeAttempts);
}
