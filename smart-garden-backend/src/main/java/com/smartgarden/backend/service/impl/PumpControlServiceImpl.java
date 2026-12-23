package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.config.PumpProperties;
import com.smartgarden.backend.dto.ActiveRunResponse;
import com.smartgarden.backend.dto.DeviceCommandResponse;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.entity.DeviceCommand;
import com.smartgarden.backend.entity.DeviceCommand.Action;
import com.smartgarden.backend.entity.DeviceCommand.State;
import com.smartgarden.backend.entity.StopReason;
import com.smartgarden.backend.entity.WateringLog;
import com.smartgarden.backend.entity.WateringSchedule;
import com.smartgarden.backend.entity.WateringSource;
import com.smartgarden.backend.entity.WateringStatus;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.mqtt.DeviceMqttGateway;
import com.smartgarden.backend.mqtt.DeviceMqttGateway.Ack;
import com.smartgarden.backend.mqtt.DeviceMqttGateway.Status;
import com.smartgarden.backend.repository.DeviceCommandRepository;
import com.smartgarden.backend.repository.DeviceRepository;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.service.DeviceRegistry;
import com.smartgarden.backend.service.NotificationService;
import com.smartgarden.backend.service.PumpControlService;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.context.ApplicationEventPublisher;
import com.smartgarden.backend.realtime.DashboardUpdate;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PumpControlServiceImpl implements PumpControlService {
	private static final Logger log = LoggerFactory.getLogger(PumpControlServiceImpl.class);
	private static final List<State> IN_FLIGHT = List.of(State.PENDING, State.PUBLISHED);
	private static final long COMMAND_TTL_SECONDS = 25;
	private static final long RETRY_SECONDS = 5;
	private static final int MAX_ATTEMPTS = 3;
	private static final long STATUS_FRESH_SECONDS = 45;
	private static final int FIRMWARE_MAX_SECONDS = 900;

	private final DeviceRegistry registry;
	private final DeviceRepository devices;
	private final DeviceCommandRepository commands;
	private final WateringLogRepository runs;
	private final NotificationService notifications;
	private final DeviceMqttGateway mqtt;
	private final PumpProperties properties;
	private final TransactionTemplate transactions;
	private final Clock clock;

	private final ApplicationEventPublisher events;

	public PumpControlServiceImpl(DeviceRegistry registry, DeviceRepository devices, DeviceCommandRepository commands,
			WateringLogRepository runs, NotificationService notifications, DeviceMqttGateway mqtt,
			PumpProperties properties, TransactionTemplate transactions, Clock clock, ApplicationEventPublisher events) {
		this.registry = registry;
		this.devices = devices;
		this.commands = commands;
		this.runs = runs;
		this.notifications = notifications;
		this.mqtt = mqtt;
		this.properties = properties;
		this.transactions = transactions;
		this.clock = clock;
		this.events = events;
	}

	@Override
	@Transactional(readOnly = true)
	public PumpStatusResponse getStatus(String deviceId) {
		Device device = registry.require(registry.controlTarget(deviceId));
		boolean reachable = fresh(device, clock.instant(), mqtt.activeSession());
		ActiveRunResponse active = active(device.getDeviceId())
				.map(run -> toActive(run, reachable ? device.getRemainingSeconds() : null)).orElse(null);
		return new PumpStatusResponse(device.getDeviceId(), reachable, device.getPump(), device.getWater(),
				device.getMode(), device.getStopReason(), reachable ? device.getRemainingSeconds() : null,
				device.getLastStatusReceivedAt(), active, reachable ? null : "Waiting for live MQTT status");
	}

	@Override
	@Transactional
	public DeviceCommandResponse submit(String deviceId, Action action, Integer durationSeconds) {
		String id = registry.controlTarget(deviceId);
		Device device = devices.lockById(id).orElseThrow(DeviceRegistry::notFound);
		return DeviceCommandResponse.from(queue(device, action, durationSeconds, WateringSource.MANUAL, null));
	}

	@Override
	@Transactional(readOnly = true)
	public DeviceCommandResponse getCommand(String deviceId, String commandId) {
		String id = registry.controlTarget(deviceId);
		return DeviceCommandResponse.from(commands.findByDeviceIdAndCommandId(id, commandId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COMMAND_NOT_FOUND", "Command not found")));
	}

	@Override
	@Transactional
	public void startScheduled(WateringSchedule schedule) {
		String id = schedule.getDeviceId();
		Optional<Device> device = id == null ? Optional.empty() : devices.lockById(id);
		if (device.isEmpty()) {
			recordScheduleSkipped(schedule, "Schedule has no registered device");
			return;
		}
		try {
			queue(device.get(), Action.ON, schedule.getDurationSeconds(), WateringSource.SCHEDULE, schedule.getId());
			events.publishEvent(DashboardUpdate.garden(id));
		} catch (ApiException e) {
			recordScheduleSkipped(schedule, e.getMessage());
		}
	}

	@Override
	@Transactional
	public void recordScheduleSkipped(WateringSchedule schedule, String reason) {
		runs.save(WateringLog.rejected(schedule.getDeviceId(), null, WateringSource.SCHEDULE, schedule.getId(),
				schedule.getDurationSeconds(), clock.instant(), WateringStatus.SKIPPED, reason));
		events.publishEvent(DashboardUpdate.garden(schedule.getDeviceId()));
	}

	private DeviceCommand queue(Device device, Action action, Integer duration, WateringSource source, Long scheduleId) {
		Instant now = clock.instant();
		String id = device.getDeviceId();
		int max = Math.min(properties.maxRunSeconds(), FIRMWARE_MAX_SECONDS);
		if (action == Action.ON && duration != null && (duration < 1 || duration > max)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION", "Duration must be 1–" + max + " seconds");
		}
		if (action == Action.ON && duration == null) duration = max;
		if (action != Action.OFF && !fresh(device, now, mqtt.activeSession())) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEVICE_OFFLINE", "No live status from ESP32");
		}
		if (action == Action.ON && (Boolean.TRUE.equals(device.getPump()) || active(id).isPresent())) {
			throw new ApiException(HttpStatus.CONFLICT, "PUMP_ALREADY_RUNNING", "A watering run is already active");
		}
		commands.findFirstByDeviceIdAndStateIn(id, IN_FLIGHT).ifPresent(previous -> {
			if (!now.isBefore(previous.getExpiresAt())) {
				expire(previous);
			} else if (action == Action.OFF) {
				previous.supersede();
			} else {
				throw new ApiException(HttpStatus.CONFLICT, "COMMAND_IN_PROGRESS", "A pump command is still pending");
			}
			commands.flush();
		});
		return commands.save(new DeviceCommand(UUID.randomUUID().toString(), id, action, duration, source, scheduleId,
				now, now.plusSeconds(COMMAND_TTL_SECONDS).truncatedTo(ChronoUnit.SECONDS)));
	}

	@Scheduled(fixedDelayString = "${mqtt.dispatch-interval-ms:300}")
	public void dispatchCommands() {
		for (DeviceCommand candidate : commands.findTop32ByStateInAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
				IN_FLIGHT, clock.instant())) {
			Integer attempt = transactions.execute(transaction -> reserveAttempt(candidate));
			if (attempt != null) {
				transactions.executeWithoutResult(transaction -> publishAttempt(candidate, attempt));
			}
		}
	}

	private Integer reserveAttempt(DeviceCommand candidate) {
		Device device = devices.lockById(candidate.getDeviceId()).orElseThrow(DeviceRegistry::notFound);
		DeviceCommand command = commands.findById(candidate.getCommandId()).orElseThrow();
		Instant now = clock.instant();
		if (!command.inFlight() || now.isBefore(command.getNextAttemptAt())) return null;
		if (!now.isBefore(command.getExpiresAt())) {
			expire(command);
			return null;
		}
		String session = mqtt.activeSession();
		if (session == null || (command.getAction() != Action.OFF && !fresh(device, now, session))) {
			command.defer(now.plusSeconds(1));
			return null;
		}
		Instant next = command.getAttempts() + 1 >= MAX_ATTEMPTS
				? command.getExpiresAt() : now.plusSeconds(RETRY_SECONDS);
		command.reserveAttempt(now, next);
		return command.getAttempts();
	}

	private void publishAttempt(DeviceCommand candidate, int attempt) {
		Device device = devices.lockById(candidate.getDeviceId()).orElseThrow(DeviceRegistry::notFound);
		DeviceCommand command = commands.findById(candidate.getCommandId()).orElseThrow();
		Instant now = clock.instant();
		String session = mqtt.activeSession();
		if (!command.inFlight() || command.getAttempts() != attempt || !now.isBefore(command.getExpiresAt())
				|| session == null || (command.getAction() != Action.OFF && !fresh(device, now, session))) return;
		try {
			mqtt.publish(command, session);
			command.published();
		} catch (MqttException e) {
			log.warn("MQTT delivery of {} is uncertain: {}", command.getCommandId(), e.getMessage());
		}
	}

	private void expire(DeviceCommand command) {
		command.expire();
		if (command.getAction() == Action.ON && command.getState() == State.EXPIRED) {
			recordFailedStart(command, command.getMessage(), clock.instant());
		}
	}

	@EventListener
	@Transactional
	public void onAck(Ack ack) {
		devices.lockById(ack.deviceId()).ifPresent(device ->
				commands.findByDeviceIdAndCommandId(ack.deviceId(), ack.commandId())
						.filter(command -> command.getFirstSentAt() != null && command.getAcknowledgedAt() == null)
						.ifPresent(command -> {
							applyAck(command, ack);
							events.publishEvent(DashboardUpdate.garden(ack.deviceId()));
						}));
	}

	private void applyAck(DeviceCommand command, Ack ack) {
		boolean current = command.getState() != State.SUPERSEDED
				&& commands.findFirstByDeviceIdOrderByCreatedAtDesc(ack.deviceId())
						.map(latest -> latest.getCommandId().equals(ack.commandId())).orElse(false);
		command.acknowledge(ack.receivedAt(), ack.accepted(), ack.code(), ack.message(), ack.pump(), ack.water(), ack.mode());
		if (command.getAction() == Action.ON && ack.accepted()) {
			recordStarted(command, ack, current);
		} else if (command.getAction() == Action.ON && command.getState() == State.REJECTED) {
			recordFailedStart(command, ack.code() + ": " + ack.message(), ack.receivedAt());
		}
		if ("WATER_EMPTY".equals(ack.code())) notifications.notifyWaterEmpty(ack.deviceId());
	}

	private void recordStarted(DeviceCommand command, Ack ack, boolean current) {
		if (runs.existsByCommandId(command.getCommandId())) return;
		// Duplicate ACKs contain the current relay state and may arrive after the run ended.
		Instant started = command.getAttempts() == 1 && !ack.duplicate() ? ack.receivedAt() : command.getFirstSentAt();
		WateringLog run = WateringLog.running(ack.deviceId(), command.getCommandId(), command.getSource(),
				command.getScheduleId(), command.getDurationSeconds(), started);
		if (!current || active(ack.deviceId()).isPresent()) {
			run.markUnconfirmedEnd(null, ack.receivedAt(), "Start confirmed after a newer command or run");
		} else if (ack.duplicate() && (!ack.pump() || !"manual_on".equals(ack.mode()))) {
			run.markUnconfirmedEnd(null, ack.receivedAt(), "Start confirmed; end time is unknown");
		}
		runs.save(run);
	}

	private void recordFailedStart(DeviceCommand command, String message, Instant at) {
		if (!runs.existsByCommandId(command.getCommandId())) {
			runs.save(WateringLog.rejected(command.getDeviceId(), command.getCommandId(), command.getSource(),
					command.getScheduleId(), command.getDurationSeconds(), at, WateringStatus.SKIPPED, message));
		}
	}

	@EventListener
	@Transactional
	public void onStatus(Status status) {
		if (status.retained() && status.online()) return;
		devices.lockById(status.deviceId()).ifPresent(device -> {
			boolean wasFresh = fresh(device, status.receivedAt(), status.session());
			Boolean previousPump = device.getPump();
			Boolean previousWater = device.getWater();
			device.observe(status.session(), status.receivedAt(), status.online(), status.pump(), status.water(),
					status.mode(), status.stopReason(), status.remainingSeconds());
			events.publishEvent(DashboardUpdate.garden(status.deviceId()));
			if (!status.online()) return;
			if (Boolean.FALSE.equals(status.water()) && (!wasFresh || !Boolean.FALSE.equals(previousWater))) {
				notifications.notifyWaterEmpty(status.deviceId());
			}
			Optional<WateringLog> active = active(status.deviceId());
			if (active.isPresent()) {
				WateringLog run = active.get();
				if ("BOOT".equals(status.stopReason())) {
					run.markUnconfirmedEnd(StopReason.DEVICE_RESTARTED, status.receivedAt(),
							"ESP32 restarted; end time is unknown");
				} else if (!Boolean.TRUE.equals(status.pump())) {
					StopReason reason = stopReason(status.stopReason());
					if (wasFresh) {
						run.finish(reason, status.receivedAt(), null);
					} else {
						run.markUnconfirmedEnd(reason, status.receivedAt(), "Stop observed after a gap; end time is unknown");
					}
				}
			} else if (wasFresh && Boolean.FALSE.equals(previousPump)
					&& Boolean.TRUE.equals(status.pump()) && "automatic".equals(status.mode())) {
				runs.save(WateringLog.running(status.deviceId(), null, WateringSource.AUTO, null, null, status.receivedAt()));
			}
		});
	}

	@Override
	public void monitorActiveRun() {
		Instant now = clock.instant();
		Instant cutoff = now.minusSeconds(FIRMWARE_MAX_SECONDS + properties.stopGraceSeconds());
		for (WateringLog run : runs.findByDeviceIdIsNotNullAndStatusAndStartedAtBefore(WateringStatus.RUNNING, cutoff)) {
			transactions.executeWithoutResult(transaction -> {
				devices.lockById(run.getDeviceId()).orElseThrow(DeviceRegistry::notFound);
				runs.findById(run.getId()).filter(current -> current.getStatus() == WateringStatus.RUNNING)
						.ifPresent(current -> {
							current.markUnconfirmedEnd(StopReason.DEVICE_UNREACHABLE, now, "No stop status received from ESP32");
							notifications.notifyDeviceError(run.getDeviceId(), "No stop status received from ESP32");
							events.publishEvent(DashboardUpdate.garden(run.getDeviceId()));
						});
			});
		}
	}

	private Optional<WateringLog> active(String id) {
		return runs.findFirstByDeviceIdAndStatus(id, WateringStatus.RUNNING);
	}

	private boolean fresh(Device device, Instant now, String session) {
		return session != null && session.equals(device.getMqttSession()) && device.isOnline()
				&& device.getLastStatusReceivedAt() != null
				&& device.getLastStatusReceivedAt().plusSeconds(STATUS_FRESH_SECONDS).isAfter(now);
	}

	private ActiveRunResponse toActive(WateringLog run, Integer remaining) {
		int duration = run.getRequestedDurationSeconds() == null ? FIRMWARE_MAX_SECONDS : run.getRequestedDurationSeconds();
		Instant deadline = run.getStartedAt().plusSeconds(duration);
		long seconds = remaining == null ? Math.max(0, Duration.between(clock.instant(), deadline).toSeconds()) : remaining;
		return new ActiveRunResponse(run.getId(), run.getSource(), run.getStartedAt(), run.getRequestedDurationSeconds(),
				false, deadline, seconds);
	}

	private StopReason stopReason(String reason) {
		if (reason == null) return StopReason.DEVICE_STOPPED;
		return switch (reason) {
			case "MANUAL_OFF" -> StopReason.MANUAL_STOP;
			case "DURATION_REACHED" -> StopReason.DURATION_REACHED;
			case "WATER_EMPTY" -> StopReason.WATER_EMPTY;
			case "MAX_RUN_TIME" -> StopReason.MAX_RUN_TIME;
			case "SOIL_TARGET_REACHED" -> StopReason.SOIL_TARGET_REACHED;
			case "SOIL_NO_RESPONSE" -> StopReason.SOIL_NO_RESPONSE;
			case "SOIL_SENSOR_FAULT" -> StopReason.SOIL_SENSOR_FAULT;
			case "DEVICE_ERROR" -> StopReason.DEVICE_ERROR;
			case "BOOT" -> StopReason.DEVICE_RESTARTED;
			default -> StopReason.DEVICE_STOPPED;
		};
	}
}
