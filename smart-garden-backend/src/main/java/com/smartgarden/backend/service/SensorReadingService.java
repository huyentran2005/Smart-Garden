package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;

import java.util.Optional;

public interface SensorReadingService {

	Optional<LatestSensorReadingResponse> findLatestReading(Long deviceId);
}
