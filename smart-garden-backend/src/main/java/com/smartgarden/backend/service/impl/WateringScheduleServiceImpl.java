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
import com.smartgarden.backend.job.ZoneJobExecutor;
import com.smartgarden.backend.repository.WateringScheduleRepository;
import com.smartgarden.backend.repository.WateringScheduleSkipRepository;
import com.smartgarden.backend.repository.ZoneRepository;
import com.smartgarden.backend.service.PumpControlService;
import com.smartgarden.backend.service.WateringScheduleService;
import com.smartgarden.backend.service.ZoneAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
	private final ZoneRepository zones;
	private final ZoneJobExecutor jobs;
	private final TransactionTemplate transactions;

	public WateringScheduleServiceImpl(
			WateringScheduleRepository scheduleRepository,
			WateringScheduleSkipRepository skipRepository,
			PumpControlService pumpControlService,
			PumpProperties pumpProperties,
			WateringProperties wateringProperties,
			Clock clock,
			ZoneId zone, ZoneRepository zones, ZoneJobExecutor jobs, TransactionTemplate transactions) {
		this.scheduleRepository = scheduleRepository;
		this.skipRepository = skipRepository;
		this.pumpControlService = pumpControlService;
		this.pumpProperties = pumpProperties;
		this.wateringProperties = wateringProperties;
		this.clock = clock;
		this.zone = zone;
		this.zones = zones;
		this.jobs = jobs;
		this.transactions = transactions;
	}


	@Override
	@Transactional(readOnly = true)
	public List<ScheduleResponse> list(Long zoneId) {
		Map<Long, Set<LocalDate>> skips = loadSkips(zoneId, today());
		return scheduleRepository.findByZoneIdOrderByDayOfWeekAscStartTimeAsc(zoneId).stream()
				.map(s -> toResponse(s, skips))
				.toList();
	}

	@Override
	@Transactional
	public List<ScheduleResponse> create(Long zoneId, CreateScheduleRequest request) {
		lockZone(zoneId);
		validateDuration(request.durationSeconds());
		LocalTime start = truncateToMinute(request.startTime());
		boolean enabled = request.enabled() == null || request.enabled();
		Set<Integer> days = new TreeSet<>(request.daysOfWeek());

		for (int day : days) {
			assertNoConflict(zoneId, day, start, request.durationSeconds(), null);
		}

		var now = clock.instant();
		List<WateringSchedule> created = new ArrayList<>();
		for (int day : days) {
			created.add(new WateringSchedule(zoneId, day, start, request.durationSeconds(), enabled, now));
		}
		return scheduleRepository.saveAll(created).stream()
				.map(s -> toResponse(s, Map.of()))
				.toList();
	}

	@Override
	@Transactional
	public ScheduleResponse update(Long zoneId, Long id, UpdateScheduleRequest request) {
		lockZone(zoneId);
		WateringSchedule schedule = find(zoneId, id);
		validateDuration(request.durationSeconds());
		LocalTime start = truncateToMinute(request.startTime());
		assertNoConflict(zoneId, request.dayOfWeek(), start, request.durationSeconds(), id);

		schedule.update(request.dayOfWeek(), start, request.durationSeconds(),
				request.enabled(), clock.instant());
		WateringSchedule saved = scheduleRepository.save(schedule);
		return toResponse(saved, loadSkips(zoneId, today()));
	}

	@Override
	@Transactional
	public ScheduleResponse setEnabled(Long zoneId, Long id, boolean enabled) {
		lockZone(zoneId);
		scheduleRepository.updateEnabled(zoneId, id, enabled, clock.instant());
		return toResponse(find(zoneId, id), loadSkips(zoneId, today()));
	}

	@Override
	@Transactional
	public int setAllEnabled(Long zoneId, boolean enabled) {
		lockZone(zoneId);
		return scheduleRepository.updateEnabled(zoneId, null, enabled, clock.instant());
	}

	@Override
	@Transactional
	public void delete(Long zoneId, Long id) {
		lockZone(zoneId);
		scheduleRepository.delete(find(zoneId, id));
	}

	@Override
	@Transactional
	public void deleteAll(Long zoneId) {
		lockZone(zoneId);
		scheduleRepository.deleteForZone(zoneId);
	}


	@Override
	@Transactional(readOnly = true)
	public Optional<NextWateringResponse> findNext(Long zoneId) {
		return nextOccurrence(zoneId).map(this::toNext);
	}

	@Override
	@Transactional
	public NextWateringResponse skipNext(Long zoneId) {
		lockZone(zoneId);
		Occurrence next = nextOccurrence(zoneId).orElseThrow(() -> new ApiException(
				HttpStatus.NOT_FOUND, "NO_UPCOMING_SCHEDULE", "Không có lịch tưới nào sắp tới."));

		skipRepository.deleteExpiredForZone(zoneId, today().minusDays(1));
		skipRepository.save(new WateringScheduleSkip(
				next.schedule().getId(), next.dateTime().toLocalDate()));
		return toNext(next);
	}

	@Override
	@Transactional
	public void clearSkip(Long zoneId, Long scheduleId, LocalDate date) {
		lockZone(zoneId);
		find(zoneId, scheduleId);
		skipRepository.deleteByScheduleIdAndSkipDate(scheduleId, date);
	}


	@Override
	public void triggerDueSchedules() {
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), zone);
		LocalDate today = now.toLocalDate();
		LocalTime time = now.toLocalTime();
		int dayOfWeek = today.getDayOfWeek().getValue();

		Map<Long, List<WateringSchedule>> dueByZone = new HashMap<>();
		for (WateringSchedule schedule : scheduleRepository.findByEnabledTrueAndDayOfWeekOrderByStartTimeAscIdAsc(dayOfWeek)) {
			long lateSeconds = Duration.between(schedule.getStartTime(), time).toSeconds();
			if (lateSeconds < 0 || lateSeconds > wateringProperties.misfireGraceSeconds()) {
				continue;
			}
			LocalDate last = schedule.getLastTriggeredOn();
			if (last != null && !last.isBefore(today)) {
				continue;
			}
			dueByZone.computeIfAbsent(schedule.getZoneId(), ignored -> new ArrayList<>()).add(schedule);
		}
		dueByZone.forEach((zoneId, schedules) -> jobs.submit(zoneId, ZoneJobExecutor.Job.SCHEDULE,
				() -> schedules.forEach(schedule -> trigger(schedule, today))));
	}

	private void trigger(WateringSchedule schedule, LocalDate date) {
		Trigger trigger = transactions.execute(status -> {
			if (zones.lockById(schedule.getZoneId()).isEmpty()
					|| scheduleRepository.claimTrigger(schedule.getId(), date, schedule.getDayOfWeek(),
							schedule.getStartTime(), schedule.getDurationSeconds()) == 0) {
				return Trigger.IGNORED;
			}
			return skipRepository.existsByScheduleIdAndSkipDate(schedule.getId(), date)
					? Trigger.SKIPPED : Trigger.DUE;
		});
		if (trigger == Trigger.SKIPPED) {
			pumpControlService.recordScheduleSkipped(schedule, "Người dùng đã bỏ qua lượt tưới này.");
		} else if (trigger == Trigger.DUE) {
			log.info("Schedule #{} is due ({} {})", schedule.getId(), date, schedule.getStartTime());
			pumpControlService.startScheduled(schedule);
		}
	}


	private enum Trigger { IGNORED, SKIPPED, DUE }

	private record Occurrence(WateringSchedule schedule, LocalDateTime dateTime) {
	}

	private Optional<Occurrence> nextOccurrence(Long zoneId) {
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), zone);
		Map<Long, Set<LocalDate>> skips = loadSkips(zoneId, now.toLocalDate());

		Occurrence best = null;
		for (WateringSchedule schedule : scheduleRepository.findByZoneIdAndEnabledTrue(zoneId)) {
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

	private Map<Long, Set<LocalDate>> loadSkips(Long zoneId, LocalDate from) {
		Map<Long, Set<LocalDate>> result = new HashMap<>();
		for (WateringScheduleSkip skip : skipRepository.findForZone(zoneId, from)) {
			result.computeIfAbsent(skip.getScheduleId(), k -> new HashSet<>()).add(skip.getSkipDate());
		}
		return result;
	}

	private void assertNoConflict(Long zoneId, int dayOfWeek, LocalTime start, int durationSeconds, Long excludeId) {
		int cooldown = pumpProperties.cooldownSeconds();
		for (WateringSchedule other : scheduleRepository.findByZoneIdAndDayOfWeek(zoneId, dayOfWeek)) {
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

	private void lockZone(Long zoneId) {
		zones.lockById(zoneId).orElseThrow(ZoneAccessService::zoneNotFound);
	}

	private WateringSchedule find(Long zoneId, Long id) {
		return scheduleRepository.findByIdAndZoneId(id, zoneId).orElseThrow(() -> notFound(id));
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
