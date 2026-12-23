package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.LatestSensorReadingResponse;
import com.smartgarden.backend.dto.DeviceCommandResponse;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.entity.DeviceCommand.State;
import com.smartgarden.backend.entity.DeviceCommand.Action;
import com.smartgarden.backend.entity.Garden;
import com.smartgarden.backend.entity.GardenDeviceAssignment;
import com.smartgarden.backend.entity.WateringStatus;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.DeviceCommandRepository;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.GardenDeviceAssignmentRepository;
import com.smartgarden.backend.repository.GardenRepository;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.repository.WateringScheduleRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class GardenService {
	private final GardenRepository gardens;
	private final GardenDeviceAssignmentRepository assignments;
	private final DeviceRepository devices;
	private final SensorReadingRepository readings;
	private final WateringScheduleRepository schedules;
	private final WateringLogRepository runs;
	private final DeviceCommandRepository commands;
	private final PumpControlService pumpControl;
	private final WateringScheduleService wateringSchedules;
	private final Clock clock;

	public GardenService(GardenRepository gardens, GardenDeviceAssignmentRepository assignments,
			DeviceRepository devices, SensorReadingRepository readings, WateringScheduleRepository schedules,
			WateringLogRepository runs, DeviceCommandRepository commands, PumpControlService pumpControl,
			WateringScheduleService wateringSchedules, Clock clock) {
		this.gardens = gardens;
		this.assignments = assignments;
		this.devices = devices;
		this.readings = readings;
		this.schedules = schedules;
		this.runs = runs;
		this.commands = commands;
		this.pumpControl = pumpControl;
		this.wateringSchedules = wateringSchedules;
		this.clock = clock;
	}

	public record GardenResponse(Long id, String name, Instant createdAt, String deviceId,
			LatestSensorReadingResponse latestReading, PumpStatusResponse pump, NextWateringResponse nextWatering) {}

	@Transactional
	public GardenResponse create(Long ownerId, String name) {
		return snapshot(gardens.save(new Garden(ownerId, name.strip(), clock.instant())));
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public List<GardenResponse> list(Long ownerId) {
		return gardens.findByOwnerIdOrderByCreatedAtAscIdAsc(ownerId).stream().map(this::snapshot).toList();
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public GardenResponse get(Long ownerId, Long gardenId) {
		return snapshot(requireGarden(ownerId, gardenId));
	}

	@Transactional(readOnly = true)
	public Optional<GardenResponse> forDevice(Long ownerId, String deviceId) {
		return assignments.findByDeviceIdAndEndedAtIsNull(deviceId)
				.flatMap(assignment -> gardens.findByIdAndOwnerId(assignment.getGardenId(), ownerId))
				.map(this::snapshot)
				.filter(garden -> deviceId.equals(garden.deviceId()));
	}

	@Transactional
	public void assignDevice(Long ownerId, Long gardenId, String deviceId) {
		var device = devices.lockById(deviceId).filter(d -> ownerId.equals(d.getOwnerId()))
				.orElseThrow(DeviceRegistry::notFound);
		gardens.lockOwned(gardenId, ownerId).orElseThrow(GardenService::gardenNotFound);
		var target = assignments.findByGardenIdAndEndedAtIsNull(gardenId);
		if (target.isPresent()) {
			if (deviceId.equals(target.get().getDeviceId())) return;
			throw new ApiException(HttpStatus.CONFLICT, "GARDEN_ALREADY_HAS_DEVICE", "Garden already has an ESP32");
		}

		var current = assignments.findByDeviceIdAndEndedAtIsNull(deviceId);
		Instant now = clock.instant();
		if (current.isPresent()) {
			if (Boolean.TRUE.equals(device.getPump())
					|| runs.findFirstByDeviceIdAndStatus(deviceId, WateringStatus.RUNNING).isPresent()
					|| commands.findFirstByDeviceIdAndStateIn(deviceId, List.of(State.PENDING, State.PUBLISHED)).isPresent()) {
				throw new ApiException(HttpStatus.CONFLICT, "DEVICE_WATERING_IN_PROGRESS",
						"Wait for the pump and pending commands to stop before moving the ESP32");
			}
			var previous = current.get();
			previous.end(now);
			assignments.flush();
			schedules.archiveForGarden(deviceId, previous.getGardenId(), now);
		}
		Instant startedAt = current.isPresent() ? now : device.getCreatedAt();
		assignments.save(new GardenDeviceAssignment(gardenId, deviceId, startedAt));
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public String lockDeviceForGarden(Long ownerId, Long gardenId) {
		requireGarden(ownerId, gardenId);
		var assignment = assignments.findByGardenIdAndEndedAtIsNull(gardenId)
				.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "GARDEN_DEVICE_REQUIRED", "Assign an ESP32 first"));
		devices.lockById(assignment.getDeviceId()).orElseThrow(DeviceRegistry::notFound);
		if (assignments.findByGardenIdAndEndedAtIsNull(gardenId)
				.filter(current -> current.getId().equals(assignment.getId())).isEmpty()) {
			throw new ApiException(HttpStatus.CONFLICT, "GARDEN_DEVICE_CHANGED", "Garden ESP32 changed. Retry the request");
		}
		return assignment.getDeviceId();
	}

	@Transactional
	public DeviceCommandResponse submitPumpCommand(Long ownerId, Long gardenId, Action action, Integer duration) {
		return pumpControl.submit(lockDeviceForGarden(ownerId, gardenId), action, duration);
	}

	@Transactional(readOnly = true)
	public DeviceCommandResponse getPumpCommand(Long ownerId, Long gardenId, String commandId) {
		requireGarden(ownerId, gardenId);
		return commands.findById(commandId)
				.filter(command -> assignments.containsCommand(gardenId, command.getDeviceId(), command.getCreatedAt()))
				.map(DeviceCommandResponse::from)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COMMAND_NOT_FOUND", "Command not found"));
	}

	@Transactional(readOnly = true)
	public List<LatestSensorReadingResponse> sensorHistory(Long ownerId, Long gardenId, Instant before, int limit) {
		requireGarden(ownerId, gardenId);
		return readings.findGardenHistory(gardenId, cutoff(before), PageRequest.of(0, limit)).stream()
				.map(LatestSensorReadingResponse::from).toList();
	}

	@Transactional(readOnly = true)
	public List<WateringRunResponse> wateringHistory(Long ownerId, Long gardenId, Instant before, int limit) {
		requireGarden(ownerId, gardenId);
		Instant now = clock.instant();
		return runs.findGardenHistory(gardenId, cutoff(before), PageRequest.of(0, limit)).stream()
				.map(run -> new WateringRunResponse(run.getId(), run.getSource(), run.getStatus().name(),
						run.getStartedAt(), run.getEndedAt(), run.durationAt(now),
						run.getStopReason(), run.getScheduleId(), true, run.getMessage()))
				.toList();
	}

	private GardenResponse snapshot(Garden garden) {
		var current = assignments.findByGardenIdAndEndedAtIsNull(garden.getId());
		if (current.isEmpty()) {
			return new GardenResponse(garden.getId(), garden.getName(), garden.getCreatedAt(), null, null, null, null);
		}
		var assignment = current.get();
		String deviceId = assignment.getDeviceId();
		var latest = readings.findTopByDeviceIdAndRecordedAtGreaterThanEqualOrderByRecordedAtDescEntryIdDesc(
				deviceId, assignment.getStartedAt()).map(LatestSensorReadingResponse::from).orElse(null);
		return new GardenResponse(garden.getId(), garden.getName(), garden.getCreatedAt(), deviceId, latest,
				pumpControl.getStatus(deviceId), wateringSchedules.findNext(deviceId).orElse(null));
	}

	private Instant cutoff(Instant before) {
		return before == null ? clock.instant() : before;
	}

	private Garden requireGarden(Long ownerId, Long gardenId) {
		return gardens.findByIdAndOwnerId(gardenId, ownerId).orElseThrow(GardenService::gardenNotFound);
	}

	private static ApiException gardenNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "GARDEN_NOT_FOUND", "Garden not found");
	}
}
