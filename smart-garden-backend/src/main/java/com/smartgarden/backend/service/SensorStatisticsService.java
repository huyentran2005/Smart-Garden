package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.Granularity;
import com.smartgarden.backend.dto.SensorStatisticsResponse;

import java.time.LocalDate;

public interface SensorStatisticsService {

	SensorStatisticsResponse getStatistics(LocalDate from, LocalDate to, Granularity granularity);
}
