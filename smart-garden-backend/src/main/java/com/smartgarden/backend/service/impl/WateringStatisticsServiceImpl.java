package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.config.PumpProperties;
import com.smartgarden.backend.dto.DayWateringStat;
import com.smartgarden.backend.dto.SourceStat;
import com.smartgarden.backend.dto.WateringRunResponse;
import com.smartgarden.backend.dto.WateringStatisticsResponse;
import com.smartgarden.backend.entity.StopReason;
import com.smartgarden.backend.entity.WateringLog;
import com.smartgarden.backend.entity.WateringSource;
import com.smartgarden.backend.entity.WateringStatus;
import com.smartgarden.backend.repository.SensorStatisticsRepository;
import com.smartgarden.backend.repository.WateringLogRepository;
import com.smartgarden.backend.service.WateringStatisticsService;
import com.smartgarden.backend.service.DeviceRegistry;
import com.smartgarden.backend.util.DateRange;
import com.smartgarden.backend.util.DateRangeResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class WateringStatisticsServiceImpl implements WateringStatisticsService {

	private static final int MAX_HISTORY_ROWS = 1000;

	private final WateringLogRepository logRepository;
	private final SensorStatisticsRepository sensorStatisticsRepository;
	private final DateRangeResolver rangeResolver;
	private final PumpProperties pumpProperties;
	private final Clock clock;
	private final ZoneId zone;
	private final DeviceRegistry registry;

	public WateringStatisticsServiceImpl(
			WateringLogRepository logRepository,
			SensorStatisticsRepository sensorStatisticsRepository,
			DateRangeResolver rangeResolver,
			PumpProperties pumpProperties,
			Clock clock,
			ZoneId zone, DeviceRegistry registry) {
		this.logRepository = logRepository;
		this.sensorStatisticsRepository = sensorStatisticsRepository;
		this.rangeResolver = rangeResolver;
		this.pumpProperties = pumpProperties;
		this.clock = clock;
		this.zone = zone;
		this.registry = registry;
	}

	@Override
	@Transactional(readOnly = true)
	public WateringStatisticsResponse getStatistics(String deviceId, LocalDate from, LocalDate to) {
		DateRange range = rangeResolver.resolve(from, to);
		List<Run> runs = collectRuns(registry.scope(deviceId), range, false);

		Map<LocalDate, EnumMap<WateringSource, long[]>> perDay = new LinkedHashMap<>();
		for (int i = 0; i < range.days(); i++) {
			perDay.put(range.from().plusDays(i), emptyCounters());
		}
		EnumMap<WateringSource, long[]> total = emptyCounters();

		for (Run run : runs) {
			LocalDate day = run.startedAt().atZone(zone).toLocalDate();
			EnumMap<WateringSource, long[]> dayCounters = perDay.get(day);
			add(total, run);
			if (dayCounters != null) {
				add(dayCounters, run);
			}
		}

		List<DayWateringStat> byDay = new ArrayList<>();
		for (Map.Entry<LocalDate, EnumMap<WateringSource, long[]>> entry : perDay.entrySet()) {
			List<SourceStat> bySource = toSourceStats(entry.getValue());
			long count = bySource.stream().mapToLong(SourceStat::count).sum();
			long seconds = bySource.stream().mapToLong(SourceStat::totalSeconds).sum();
			byDay.add(new DayWateringStat(entry.getKey(), count, seconds, bySource));
		}

		List<SourceStat> totalBySource = toSourceStats(total);
		return new WateringStatisticsResponse(
				range.from(), range.to(), zone.getId(),
				totalBySource.stream().mapToLong(SourceStat::count).sum(),
				totalBySource.stream().mapToLong(SourceStat::totalSeconds).sum(),
				totalBySource, byDay);
	}

	@Override
	@Transactional(readOnly = true)
	public List<WateringRunResponse> getHistory(String deviceId, LocalDate from, LocalDate to, boolean includeAttempts) {
		DateRange range = rangeResolver.resolve(from, to);
		return collectRuns(registry.scope(deviceId), range, includeAttempts).stream()
				.sorted(Comparator.comparing(Run::startedAt).reversed())
				.limit(MAX_HISTORY_ROWS)
				.map(run -> new WateringRunResponse(
						run.logId(), run.source(), run.status(), run.startedAt(), run.endedAt(),
						run.seconds(), run.stopReason(), run.scheduleId(), run.estimated(), run.message()))
				.toList();
	}


	private record Run(
			Long logId,
			WateringSource source,
			String status,
			Instant startedAt,
			Instant endedAt,
			long seconds,
			StopReason stopReason,
			Long scheduleId,
			boolean estimated,
			String message) {
	}

	private List<Run> collectRuns(String deviceId, DateRange range, boolean includeAttempts) {
		Instant now = clock.instant();
		long marginSeconds = pumpProperties.sampleIntervalSeconds();

		List<WateringStatus> wanted = includeAttempts
				? List.of(WateringStatus.RUNNING, WateringStatus.FINISHED, WateringStatus.SKIPPED, WateringStatus.FAILED)
				: List.of(WateringStatus.RUNNING, WateringStatus.FINISHED);
		List<WateringLog> logs = logRepository.findByDeviceIdAndStartedAtGreaterThanEqualAndStartedAtLessThanAndStatusIn(
				deviceId, range.start().minus(Duration.ofDays(1)), range.end(), wanted);

		List<Run> runs = new ArrayList<>();
		List<Instant[]> controlledIntervals = new ArrayList<>();

		for (WateringLog entry : logs) {
			boolean ran = entry.getStatus() == WateringStatus.RUNNING
					|| entry.getStatus() == WateringStatus.FINISHED;
			Instant end = entry.getEndedAt() != null ? entry.getEndedAt() : now;
			if (ran) {
				controlledIntervals.add(new Instant[] { entry.getStartedAt(), end });
			}
			if (entry.getStartedAt().isBefore(range.start())) {
				continue;
			}
			long seconds = entry.durationAt(now);
			runs.add(new Run(
					entry.getId(), entry.getSource(), entry.getStatus().name(),
					entry.getStartedAt(), entry.getEndedAt(), seconds,
					entry.getStopReason(), entry.getScheduleId(), deviceId != null, entry.getMessage()));
		}

		if (deviceId != null) return runs;

		long maxSeconds = (long) pumpProperties.maxRunSeconds() + pumpProperties.sampleIntervalSeconds();
		for (Object[] row : sensorStatisticsRepository.legacyPumpRuns(range.start(), range.end())) {
			Instant started = Instant.ofEpochSecond(((Number) row[0]).longValue());
			Instant lastOn = Instant.ofEpochSecond(((Number) row[1]).longValue());
			Instant ended = row[2] != null
					? Instant.ofEpochSecond(((Number) row[2]).longValue())
					: lastOn.plusSeconds(pumpProperties.sampleIntervalSeconds());

			long seconds = Math.min(Duration.between(started, ended).toSeconds(), maxSeconds);
			Instant end = started.plusSeconds(seconds);
			if (overlapsAny(controlledIntervals, started, end, marginSeconds)) {
				continue;
			}
			runs.add(new Run(null, WateringSource.AUTO, WateringStatus.FINISHED.name(),
					started, end, seconds, null, null, true, null));
		}
		return runs;
	}

	private boolean overlapsAny(List<Instant[]> intervals, Instant start, Instant end, long marginSeconds) {
		for (Instant[] interval : intervals) {
			if (start.isBefore(interval[1].plusSeconds(marginSeconds))
					&& end.isAfter(interval[0].minusSeconds(marginSeconds))) {
				return true;
			}
		}
		return false;
	}


	private EnumMap<WateringSource, long[]> emptyCounters() {
		EnumMap<WateringSource, long[]> counters = new EnumMap<>(WateringSource.class);
		for (WateringSource source : WateringSource.values()) {
			counters.put(source, new long[2]);
		}
		return counters;
	}

	private void add(EnumMap<WateringSource, long[]> counters, Run run) {
		long[] counter = counters.get(run.source());
		counter[0] += 1;
		counter[1] += run.seconds();
	}

	private List<SourceStat> toSourceStats(EnumMap<WateringSource, long[]> counters) {
		List<SourceStat> stats = new ArrayList<>();
		for (WateringSource source : WateringSource.values()) {
			long[] counter = counters.get(source);
			stats.add(new SourceStat(source, counter[0], counter[1]));
		}
		return stats;
	}
}
