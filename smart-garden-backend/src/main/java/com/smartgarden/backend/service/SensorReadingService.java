package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;

import java.util.Optional;
import java.time.Instant;
import java.util.List;

public interface SensorReadingService {

	Optional<LatestSensorReadingResponse> findLatestReading(String deviceId);

	List<LatestSensorReadingResponse> history(String deviceId, Instant before, int limit);
}
