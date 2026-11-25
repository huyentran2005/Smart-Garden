package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.config.PumpProperties;
import com.smartgarden.backend.config.WateringProperties;
import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleRequest;
import com.smartgarden.backend.entity.WateringSchedule;
import com.smartgarden.backend.entity.WateringScheduleSkip;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.WateringScheduleRepository;
import com.smartgarden.backend.repository.WateringScheduleSkipRepository;
import com.smartgarden.backend.service.PumpControlService;
import com.smartgarden.backend.service.WateringScheduleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

@Service
public class WateringScheduleServiceImpl implements WateringScheduleService {

	private static final Logger log = LoggerFactory.getLogger(WateringScheduleServiceImpl.class);

	private final WateringScheduleRepository scheduleRepository;
	private final WateringScheduleSkipRepository skipRepository;
	private final PumpControlService pumpControlService;
	private final PumpProperties pumpProperties;
	private final WateringProperties wateringProperties;
	private final Clock clock;
	private final ZoneId zone;

	public WateringScheduleServiceImpl(
			WateringScheduleRepository scheduleRepository,
			WateringScheduleSkipRepository skipRepository,
			PumpControlService pumpControlService,
			PumpProperties pumpProperties,
			WateringProperties wateringProperties,
			Clock clock,
			ZoneId zone) {
		this.scheduleRepository = scheduleRepository;
		this.skipRepository = skipRepository;
		this.pumpControlService = pumpControlService;
		this.pumpProperties = pumpProperties;
		this.wateringProperties = wateringProperties;
		this.clock = clock;
		this.zone = zone;
	}


	@Override
	@Transactional(readOnly = true)
	public List<ScheduleResponse> list() {
		Map<Long, Set<LocalDate>> skips = loadSkips(today());
		return scheduleRepository.findAllByOrderByDayOfWeekAscStartTimeAsc().stream()
				.map(s -> toResponse(s, skips))
				.toList();
	}

	@Override
	@Transactional
	public List<ScheduleResponse> create(CreateScheduleRequest request) {
		validateDuration(request.durationSeconds());
		LocalTime start = truncateToMinute(request.startTime());
		boolean enabled = request.enabled() == null || request.enabled();
		Set<Integer> days = new TreeSet<>(request.daysOfWeek());

		for (int day : days) {
			assertNoConflict(day, start, request.durationSeconds(), null);
		}

		var now = clock.instant();
		List<WateringSchedule> created = new ArrayList<>();
		for (int day : days) {
			created.add(new WateringSchedule(day, start, request.durationSeconds(), enabled, now));
		}
		return scheduleRepository.saveAll(created).stream()
				.map(s -> toResponse(s, Map.of()))
				.toList();
	}

	@Override
	@Transactional
	public ScheduleResponse update(Long id, UpdateScheduleRequest request) {
		WateringSchedule schedule = find(id);
		validateDuration(request.durationSeconds());
		LocalTime start = truncateToMinute(request.startTime());
		assertNoConflict(request.dayOfWeek(), start, request.durationSeconds(), id);

		schedule.update(request.dayOfWeek(), start, request.durationSeconds(),
				request.enabled(), clock.instant());
		WateringSchedule saved = scheduleRepository.save(schedule);
		return toResponse(saved, loadSkips(today()));
	}

	@Override
	@Transactional
	public ScheduleResponse setEnabled(Long id, boolean enabled) {
		scheduleRepository.updateEnabled(id, enabled, clock.instant());
		return toResponse(find(id), loadSkips(today()));
	}

	@Override
	@Transactional
	public int setAllEnabled(boolean enabled) {
		return scheduleRepository.updateAllEnabled(enabled, clock.instant());
	}

	@Override
	@Transactional
	public void delete(Long id) {
		if (!scheduleRepository.existsById(id)) {
			throw notFound(id);
		}
		scheduleRepository.deleteById(id);
	}

	@Override
	@Transactional
	public void deleteAll() {
		scheduleRepository.deleteAllInBatch();
	}


	@Override
	@Transactional(readOnly = true)
	public Optional<NextWateringResponse> findNext() {
		return nextOccurrence().map(this::toNext);
	}

	@Override
	@Transactional
	public NextWateringResponse skipNext() {
		Occurrence next = nextOccurrence().orElseThrow(() -> new ApiException(
				HttpStatus.NOT_FOUND, "NO_UPCOMING_SCHEDULE", "Không có lịch tưới nào sắp tới."));

		skipRepository.deleteBySkipDateBefore(today().minusDays(1));
		skipRepository.save(new WateringScheduleSkip(
				next.schedule().getId(), next.dateTime().toLocalDate()));
		return toNext(next);
	}

	@Override
	@Transactional
	public void clearSkip(Long scheduleId, LocalDate date) {
		if (!scheduleRepository.existsById(scheduleId)) {
			throw notFound(scheduleId);
		}
		skipRepository.deleteByScheduleIdAndSkipDate(scheduleId, date);
	}


	@Override
	public void triggerDueSchedules() {
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), zone);
		LocalDate today = now.toLocalDate();
		LocalTime time = now.toLocalTime();
		int dayOfWeek = today.getDayOfWeek().getValue();

		for (WateringSchedule schedule : scheduleRepository.findByEnabledTrueAndDayOfWeek(dayOfWeek)) {
			long lateSeconds = Duration.between(schedule.getStartTime(), time).toSeconds();
			if (lateSeconds < 0 || lateSeconds > wateringProperties.misfireGraceSeconds()) {
				continue;
			}
			LocalDate last = schedule.getLastTriggeredOn();
			if (last != null && !last.isBefore(today)) {
				continue;
			}
			if (scheduleRepository.claimTrigger(schedule.getId(), today) == 0) {
				continue;
			}

			log.info("Schedule #{} is due ({} {})", schedule.getId(), today, schedule.getStartTime());
			if (skipRepository.existsByScheduleIdAndSkipDate(schedule.getId(), today)) {
				pumpControlService.recordScheduleSkipped(schedule, "Người dùng đã bỏ qua lượt tưới này.");
			} else {
				pumpControlService.startScheduled(schedule);
			}
		}
	}


	private record Occurrence(WateringSchedule schedule, LocalDateTime dateTime) {
	}

	private Optional<Occurrence> nextOccurrence() {
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), zone);
		Map<Long, Set<LocalDate>> skips = loadSkips(now.toLocalDate());

		Occurrence best = null;
		for (WateringSchedule schedule : scheduleRepository.findByEnabledTrue()) {
			LocalDateTime dateTime = nextDateTime(schedule, now);
			Set<LocalDate> skipped = skips.getOrDefault(schedule.getId(), Set.of());
			while (skipped.contains(dateTime.toLocalDate())) {
				dateTime = dateTime.plusWeeks(1);
			}
			if (best == null || dateTime.isBefore(best.dateTime())) {
				best = new Occurrence(schedule, dateTime);
			}
		}
		return Optional.ofNullable(best);
	}

	private LocalDateTime nextDateTime(WateringSchedule schedule, LocalDateTime now) {
		LocalDate today = now.toLocalDate();
		for (int i = 0; i <= 7; i++) {
			LocalDate date = today.plusDays(i);
			if (date.getDayOfWeek().getValue() != schedule.getDayOfWeek()) {
				continue;
			}
			LocalDateTime candidate = LocalDateTime.of(date, schedule.getStartTime());
			if (candidate.isAfter(now)) {
				return candidate;
			}
		}
		throw new IllegalStateException("Cannot compute next occurrence for schedule " + schedule.getId());
	}

	private Map<Long, Set<LocalDate>> loadSkips(LocalDate from) {
		Map<Long, Set<LocalDate>> result = new HashMap<>();
		for (WateringScheduleSkip skip : skipRepository.findBySkipDateGreaterThanEqual(from)) {
			result.computeIfAbsent(skip.getScheduleId(), k -> new HashSet<>()).add(skip.getSkipDate());
		}
		return result;
	}

	private void assertNoConflict(int dayOfWeek, LocalTime start, int durationSeconds, Long excludeId) {
		int cooldown = pumpProperties.cooldownSeconds();
		for (WateringSchedule other : scheduleRepository.findByDayOfWeek(dayOfWeek)) {
			if (other.getId().equals(excludeId)) {
				continue;
			}
			int a = start.toSecondOfDay();
			int b = other.getStartTime().toSecondOfDay();
			int firstDuration = a <= b ? durationSeconds : other.getDurationSeconds();
			if (Math.abs(a - b) < firstDuration + cooldown) {
				throw new ApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT",
						"Khung giờ " + start + " " + dayLabel(dayOfWeek) + " trùng hoặc quá sát khung "
								+ other.getStartTime() + ". Hai lượt tưới phải cách nhau ít nhất thời lượng tưới + "
								+ cooldown + " giây bơm nghỉ.");
			}
		}
	}

	private void validateDuration(int durationSeconds) {
		if (durationSeconds < 1 || durationSeconds > pumpProperties.maxRunSeconds()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION",
					"durationSeconds phải từ 1 đến " + pumpProperties.maxRunSeconds() + " giây.");
		}
	}

	private LocalTime truncateToMinute(LocalTime time) {
		return time.truncatedTo(ChronoUnit.MINUTES);
	}

	private LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), zone);
	}

	private WateringSchedule find(Long id) {
		return scheduleRepository.findById(id).orElseThrow(() -> notFound(id));
	}

	private ApiException notFound(Long id) {
		return new ApiException(HttpStatus.NOT_FOUND, "SCHEDULE_NOT_FOUND",
				"Không tìm thấy lịch tưới #" + id);
	}

	private String dayLabel(int dayOfWeek) {
		return dayOfWeek == 7 ? "Chủ nhật" : "Thứ " + (dayOfWeek + 1);
	}

	private ScheduleResponse toResponse(WateringSchedule s, Map<Long, Set<LocalDate>> skips) {
		List<LocalDate> skipped = skips.getOrDefault(s.getId(), Set.of()).stream().sorted().toList();
		return new ScheduleResponse(s.getId(), s.getDayOfWeek(), s.getStartTime(),
				s.getDurationSeconds(), s.isEnabled(), skipped);
	}

	private NextWateringResponse toNext(Occurrence o) {
		WateringSchedule s = o.schedule();
		return new NextWateringResponse(
				s.getId(),
				o.dateTime().atZone(zone).toInstant(),
				s.getDayOfWeek(),
				s.getStartTime(),
				s.getDurationSeconds());
	}
}
