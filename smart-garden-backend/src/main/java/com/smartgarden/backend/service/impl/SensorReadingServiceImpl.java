package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.mqtt.DeviceMqttGateway.Telemetry;
import com.smartgarden.backend.realtime.DashboardUpdate;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.service.DeviceRegistry;
import com.smartgarden.backend.service.SensorReadingService;
import org.springframework.context.event.EventListener;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class SensorReadingServiceImpl implements SensorReadingService {

	private final SensorReadingRepository sensorReadingRepository;
	private final DeviceRepository devices;
	private final DeviceRegistry registry;
	private final Clock clock;
	private final ApplicationEventPublisher events;

	public SensorReadingServiceImpl(SensorReadingRepository sensorReadingRepository, DeviceRepository devices,
			DeviceRegistry registry, Clock clock, ApplicationEventPublisher events) {
		this.sensorReadingRepository = sensorReadingRepository;
		this.devices = devices;
		this.registry = registry;
		this.clock = clock;
		this.events = events;
	}

	@Override
	public Optional<LatestSensorReadingResponse> findLatestReading(String deviceId) {
		return sensorReadingRepository.findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(registry.scope(deviceId))
				.map(LatestSensorReadingResponse::from);
	}

	@Override
	public List<LatestSensorReadingResponse> history(String deviceId, Instant before, int limit) {
		return sensorReadingRepository.findByDeviceIdAndRecordedAtLessThanOrderByRecordedAtDescEntryIdDesc(
				registry.scope(deviceId), before == null ? clock.instant() : before, PageRequest.of(0, limit))
				.stream().map(LatestSensorReadingResponse::from).toList();
	}

	@EventListener
	@Transactional
	public void onTelemetry(Telemetry sample) {
		if (!devices.existsById(sample.deviceId())) return;
		sensorReadingRepository.save(new SensorReading(sample.deviceId(), sample.receivedAt(), sample.temperature(),
				sample.airHumidity(), sample.soil(), sample.light(),
				(short) (sample.pump() ? 1 : 0), (short) (sample.water() ? 1 : 0)));
		events.publishEvent(DashboardUpdate.garden(sample.deviceId()));
	}

}
