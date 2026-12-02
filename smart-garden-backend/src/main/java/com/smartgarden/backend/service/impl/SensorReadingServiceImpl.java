package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.service.SensorReadingService;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class SensorReadingServiceImpl implements SensorReadingService {

	private final SensorReadingRepository sensorReadingRepository;

	public SensorReadingServiceImpl(SensorReadingRepository sensorReadingRepository) {
		this.sensorReadingRepository = sensorReadingRepository;
	}

	@Override
	public Optional<LatestSensorReadingResponse> findLatestReading(Long deviceId) {
		return sensorReadingRepository.findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(deviceId)
				.map(this::toResponse);
	}

	private LatestSensorReadingResponse toResponse(SensorReading reading) {
		return new LatestSensorReadingResponse(
				reading.getRecordedAt(),
				reading.getTemperature(),
				reading.getAirHumidity(),
				reading.getSoil(),
				reading.getLight(),
				reading.getPumpStatus(),
				reading.getWaterStatus());
	}
}
