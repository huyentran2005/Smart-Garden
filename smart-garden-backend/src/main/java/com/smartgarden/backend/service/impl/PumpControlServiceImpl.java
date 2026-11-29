package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.client.Esp32PumpClient;
import com.smartgarden.backend.client.Esp32Result;
import com.smartgarden.backend.config.PumpProperties;
import com.smartgarden.backend.dto.ActiveRunResponse;
import com.smartgarden.backend.dto.Esp32PumpStatusDto;
import com.smartgarden.backend.dto.PumpStatusResponse;
import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.entity.StopReason;
import com.smartgarden.backend.entity.WateringLog;
import com.smartgarden.backend.entity.WateringSchedule;
import com.smartgarden.backend.entity.WateringSource;
import com.smartgarden.backend.entity.WateringStatus;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.service.NotificationService;
import com.smartgarden.backend.service.PumpControlService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class PumpControlServiceImpl implements PumpControlService {

	private static final Logger log = LoggerFactory.getLogger(PumpControlServiceImpl.class);

	private static final String MODE_AUTOMATIC = "automatic";
	private static final String WATER_EMPTY_MESSAGE = "Đã hết nước, cần bổ sung nước vào bể.";

	private final Esp32PumpClient client;
	private final WateringLogRepository logRepository;
	private final SensorReadingRepository sensorReadingRepository;
	private final NotificationService notificationService;
	private final PumpProperties props;
	private final Clock clock;

	private final ReentrantLock lock = new ReentrantLock();
	private Long polledRunId;
	private Instant lastPollAt = Instant.EPOCH;

	public PumpControlServiceImpl(
			Esp32PumpClient client,
			WateringLogRepository logRepository,
			SensorReadingRepository sensorReadingRepository,
			NotificationService notificationService,
			PumpProperties props,
			Clock clock) {
		this.client = client;
		this.logRepository = logRepository;
		this.sensorReadingRepository = sensorReadingRepository;
		this.notificationService = notificationService;
		this.props = props;
		this.clock = clock;
	}


	@Override
	public PumpStatusResponse getStatus() {
		Esp32Result result = client.getStatus();
		ActiveRunResponse active = logRepository.findFirstByStatus(WateringStatus.RUNNING)
				.map(this::toActive)
				.orElse(null);

		if (result.accepted()) {
			Esp32PumpStatusDto device = result.body();
			return new PumpStatusResponse(
					true, device.pump(), device.waterAvailable(), device.mode(), active, null);
		}

		Boolean waterFromDb = sensorReadingRepository.findTopByOrderByRecordedAtDesc()
				.map(SensorReading::getWaterStatus)
				.map(status -> status.intValue() == 1)
				.orElse(null);
		return new PumpStatusResponse(false, null, waterFromDb, null, active, classify(result).message());
	}

	@Override
	public PumpStatusResponse startManual(Integer durationSeconds) {
		if (durationSeconds != null && (durationSeconds < 1 || durationSeconds > props.maxRunSeconds())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION",
					"durationSeconds phải từ 1 đến " + props.maxRunSeconds()
							+ " giây (bỏ trống để bật đến khi bấm tắt).");
		}

		lock.lock();
		try {
			StartAttempt attempt = attemptStart(WateringSource.MANUAL, null, durationSeconds);
			if (!attempt.started()) {
				throw new ApiException(attempt.status(), attempt.code(), attempt.message());
			}
		} finally {
			lock.unlock();
		}
		return getStatus();
	}

	@Override
	public PumpStatusResponse stopManual() {
		lock.lock();
		try {
			Optional<WateringLog> running = logRepository.findFirstByStatus(WateringStatus.RUNNING);

			String modeBefore;
			if (running.isPresent()) {
				modeBefore = running.get().getRestoreMode();
			} else {
				Esp32Result status = client.getStatus();
				if (!status.accepted()) {
					throw toApiException(classify(status));
				}
				modeBefore = status.mode();
			}

			Instant stopRequestedAt = clock.instant();
			Esp32Result off = client.turnOff();
			if (!off.accepted()) {
				throw toApiException(classify(off));
			}

			running.ifPresent(run -> finishRun(run, StopReason.MANUAL_STOP, stopRequestedAt, null));
			restoreMode(modeBefore);
		} finally {
			lock.unlock();
		}
		return getStatus();
	}

	@Override
	public PumpStatusResponse setAutomatic() {
		lock.lock();
		try {
			if (logRepository.existsByStatus(WateringStatus.RUNNING)) {
				throw new ApiException(HttpStatus.CONFLICT, "RUN_IN_PROGRESS",
						"Đang có lượt tưới, hãy tắt bơm trước khi chuyển sang chế độ tự động.");
			}
			Esp32Result result = client.setAutomatic();
			if (!result.accepted()) {
				throw toApiException(classify(result));
			}
		} finally {
			lock.unlock();
		}
		return getStatus();
	}


	@Override
	public void startScheduled(WateringSchedule schedule) {
		int duration = Math.min(schedule.getDurationSeconds(), props.maxRunSeconds());
		lock.lock();
		try {
			StartAttempt attempt = attemptStart(WateringSource.SCHEDULE, schedule.getId(), duration);
			if (attempt.started()) {
				log.info("Scheduled watering #{} started for {}s", schedule.getId(), duration);
			}
		} catch (RuntimeException e) {
			log.error("Scheduled watering #{} failed unexpectedly", schedule.getId(), e);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void recordScheduleSkipped(WateringSchedule schedule, String reason) {
		logRepository.save(WateringLog.rejected(
				WateringSource.SCHEDULE, schedule.getId(), schedule.getDurationSeconds(),
				clock.instant(), WateringStatus.SKIPPED, reason));
		log.info("Scheduled watering #{} skipped: {}", schedule.getId(), reason);
	}

	@Override
	public void monitorActiveRun() {
		if (!logRepository.existsByStatus(WateringStatus.RUNNING)) {
			return;
		}
		lock.lock();
		try {
			logRepository.findFirstByStatus(WateringStatus.RUNNING).ifPresent(this::checkRun);
		} finally {
			lock.unlock();
		}
	}


	private StartAttempt attemptStart(WateringSource source, Long scheduleId, Integer duration) {
		Instant now = clock.instant();

		if (logRepository.existsByStatus(WateringStatus.RUNNING)) {
			return recordRejection(source, scheduleId, duration, now, new Rejection(
					HttpStatus.CONFLICT, "RUN_IN_PROGRESS",
					"Đang có một lượt tưới khác, hãy tắt hoặc đợi lượt đó kết thúc.", WateringStatus.SKIPPED));
		}

		Esp32Result status = client.getStatus();
		if (!status.accepted()) {
			return recordRejection(source, scheduleId, duration, now, classify(status));
		}
		Esp32PumpStatusDto device = status.body();

		if (Boolean.TRUE.equals(device.pump())) {
			return recordRejection(source, scheduleId, duration, now, new Rejection(
					HttpStatus.CONFLICT, "PUMP_ALREADY_RUNNING",
					"Bơm đang chạy (tự động theo độ ẩm đất hoặc được bật từ bên ngoài hệ thống).",
					WateringStatus.SKIPPED));
		}
		if (Boolean.FALSE.equals(device.waterAvailable())) {
			notificationService.notifyWaterEmpty();
			return recordRejection(source, scheduleId, duration, now, new Rejection(
					HttpStatus.CONFLICT, "WATER_EMPTY", WATER_EMPTY_MESSAGE, WateringStatus.SKIPPED));
		}

		String modeBefore = device.mode();
		WateringLog run;
		try {
			run = logRepository.saveAndFlush(
					WateringLog.running(source, scheduleId, duration, now, modeBefore));
		} catch (DataIntegrityViolationException e) {
			return recordRejection(source, scheduleId, duration, now, new Rejection(
					HttpStatus.CONFLICT, "RUN_IN_PROGRESS",
					"Đang có một lượt tưới khác, hãy tắt hoặc đợi lượt đó kết thúc.", WateringStatus.SKIPPED));
		}

		Esp32Result on = client.turnOn();
		if (on.accepted()) {
			log.info("Pump on ({}), requested={}s, previous mode={}", source, duration, modeBefore);
			return StartAttempt.ok();
		}

		Rejection rejection = classify(on);
		if ("WATER_EMPTY".equals(rejection.code())) {
			notificationService.notifyWaterEmpty();
		}
		run.reject(rejection.logStatus(), rejection.message(), clock.instant());
		logRepository.save(run);
		log.warn("Pump on ({}) rejected: {} - {}", source, rejection.code(), rejection.message());
		if (on.reachable()) {
			restoreMode(modeBefore);
		}
		return StartAttempt.rejected(rejection);
	}

	private StartAttempt recordRejection(WateringSource source, Long scheduleId, Integer duration,
			Instant now, Rejection rejection) {
		logRepository.save(WateringLog.rejected(
				source, scheduleId, duration, now, rejection.logStatus(), rejection.message()));
		log.warn("Watering ({}) not started: {} - {}", source, rejection.code(), rejection.message());
		return StartAttempt.rejected(rejection);
	}


	private void checkRun(WateringLog run) {
		Instant now = clock.instant();

		if (!run.getId().equals(polledRunId)) {
			polledRunId = run.getId();
			lastPollAt = now;
		}

		Instant deadline = deadline(run);
		if (!now.isBefore(deadline)) {
			Integer requested = run.getRequestedDurationSeconds();
			boolean byDuration = requested != null && requested <= props.maxRunSeconds();
			stopRun(run, byDuration ? StopReason.DURATION_REACHED : StopReason.MAX_RUN_TIME, deadline);
			return;
		}

		if (Duration.between(lastPollAt, now).toSeconds() < props.statusPollSeconds()) {
			return;
		}
		lastPollAt = now;

		Esp32Result status = client.getStatus();
		if (!status.accepted()) {
			checkWaterFromDatabase(run, now);
			return;
		}

		Esp32PumpStatusDto device = status.body();
		boolean waterEmpty = Boolean.FALSE.equals(device.waterAvailable());

		if (!Boolean.TRUE.equals(device.pump())) {
			long elapsed = Duration.between(run.getStartedAt(), now).toSeconds();
			StopReason reason;
			String message = null;
			if (waterEmpty) {
				reason = StopReason.WATER_EMPTY;
				message = WATER_EMPTY_MESSAGE;
			} else if (elapsed >= props.maxRunSeconds() - props.statusPollSeconds()) {
				reason = StopReason.MAX_RUN_TIME;
			} else {
				reason = StopReason.DEVICE_STOPPED;
				Integer requested = run.getRequestedDurationSeconds();
				if (requested != null && elapsed + 3 < requested) {
					message = "ESP32 tự dừng bơm sau khoảng " + elapsed
							+ " giây, sớm hơn thời lượng đã đặt. Kiểm tra PUMP_MAX_RUN_TIME trong firmware.";
				}
			}
			finishRun(run, reason, now, message);
			if (waterEmpty) {
				notificationService.notifyWaterEmpty();
			}
			restoreMode(run.getRestoreMode());
			return;
		}

		if (waterEmpty) {
			stopRun(run, StopReason.WATER_EMPTY, now);
		}
	}

	private void checkWaterFromDatabase(WateringLog run, Instant now) {
		sensorReadingRepository.findTopByOrderByRecordedAtDesc().ifPresent(reading -> {
			Short water = reading.getWaterStatus();
			if (water != null && water.intValue() == 0
					&& reading.getRecordedAt().isAfter(run.getStartedAt())) {
				log.warn("Cloud telemetry reports empty water tank during run #{}", run.getId());
				stopRun(run, StopReason.WATER_EMPTY, now);
			}
		});
	}

	private void stopRun(WateringLog run, StopReason reason, Instant endedAt) {
		Esp32Result off = client.turnOff();
		if (off.accepted()) {
			finishRun(run, reason, endedAt, reason == StopReason.WATER_EMPTY ? WATER_EMPTY_MESSAGE : null);
			if (reason == StopReason.WATER_EMPTY) {
				notificationService.notifyWaterEmpty();
			}
			restoreMode(run.getRestoreMode());
			return;
		}

		long overdueSeconds = Duration.between(deadline(run), clock.instant()).toSeconds();
		log.warn("Cannot stop pump for run #{} ({}): {}", run.getId(), reason, off.deviceMessage());
		if (overdueSeconds >= props.stopGraceSeconds()) {
			String message = "Không gọi được lệnh tắt tới ESP32; bơm sẽ tự dừng theo giới hạn của firmware.";
			finishRun(run, StopReason.DEVICE_UNREACHABLE, clock.instant(), message);
			notificationService.notifyDeviceError(
					"Không kết nối được ESP32 để tắt bơm. Hãy kiểm tra thiết bị.");
		}
	}

	private void finishRun(WateringLog run, StopReason reason, Instant endedAt, String message) {
		run.finish(reason, endedAt, message);
		logRepository.save(run);
		log.info("Run #{} finished: reason={}, actual={}s",
				run.getId(), reason, run.getActualDurationSeconds());
	}

	private void restoreMode(String modeBefore) {
		if (!MODE_AUTOMATIC.equals(modeBefore)) {
			return;
		}
		Esp32Result result = client.setAutomatic();
		if (!result.accepted()) {
			log.warn("Cannot restore automatic mode: {}", result.deviceMessage());
			notificationService.notifyDeviceError(
					"Không thể trả ESP32 về chế độ tự động. Hãy bấm nút chế độ tự động.");
		}
	}


	private Instant deadline(WateringLog run) {
		Integer requested = run.getRequestedDurationSeconds();
		int seconds = requested == null
				? props.maxRunSeconds()
				: Math.min(requested, props.maxRunSeconds());
		return run.getStartedAt().plusSeconds(seconds);
	}

	private ActiveRunResponse toActive(WateringLog run) {
		Instant autoStopAt = deadline(run);
		long remaining = Math.max(0, Duration.between(clock.instant(), autoStopAt).toSeconds());
		return new ActiveRunResponse(
				run.getId(),
				run.getSource(),
				run.getStartedAt(),
				run.getRequestedDurationSeconds(),
				run.getRequestedDurationSeconds() == null,
				autoStopAt,
				remaining);
	}

	private Rejection classify(Esp32Result result) {
		if (!result.reachable()) {
			return new Rejection(HttpStatus.BAD_GATEWAY, "DEVICE_UNREACHABLE",
					"Không kết nối được tới ESP32, hãy kiểm tra thiết bị và địa chỉ IP.", WateringStatus.FAILED);
		}
		if (result.httpStatus() == 401) {
			return new Rejection(HttpStatus.BAD_GATEWAY, "DEVICE_UNAUTHORIZED",
					"ESP32 từ chối X-API-Key, hãy kiểm tra ESP32_API_KEY.", WateringStatus.FAILED);
		}
		String deviceMessage = result.deviceMessage();
		String lower = deviceMessage == null ? "" : deviceMessage.toLowerCase(Locale.ROOT);
		if (result.httpStatus() == 409) {
			if (lower.contains("empty")) {
				return new Rejection(HttpStatus.CONFLICT, "WATER_EMPTY",
						WATER_EMPTY_MESSAGE, WateringStatus.SKIPPED);
			}
			if (lower.contains("cooling")) {
				return new Rejection(HttpStatus.CONFLICT, "COOLING_DOWN",
						"Bơm đang nghỉ giữa hai lần chạy, thử lại sau khoảng "
								+ props.cooldownSeconds() + " giây.", WateringStatus.SKIPPED);
			}
			return new Rejection(HttpStatus.CONFLICT, "DEVICE_REJECTED",
					"ESP32 từ chối lệnh: " + deviceMessage, WateringStatus.SKIPPED);
		}
		return new Rejection(HttpStatus.BAD_GATEWAY, "DEVICE_ERROR",
				"ESP32 trả về lỗi HTTP " + result.httpStatus() + ".", WateringStatus.FAILED);
	}

	private ApiException toApiException(Rejection rejection) {
		return new ApiException(rejection.http(), rejection.code(), rejection.message());
	}

	private record Rejection(HttpStatus http, String code, String message, WateringStatus logStatus) {
	}

	private record StartAttempt(boolean started, HttpStatus status, String code, String message) {

		static StartAttempt ok() {
			return new StartAttempt(true, null, null, null);
		}

		static StartAttempt rejected(Rejection rejection) {
			return new StartAttempt(false, rejection.http(), rejection.code(), rejection.message());
		}
	}
}
