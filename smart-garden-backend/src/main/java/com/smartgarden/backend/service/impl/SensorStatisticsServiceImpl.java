package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.config.StatisticsProperties;
import com.smartgarden.backend.dto.Granularity;
import com.smartgarden.backend.dto.MetricSummary;
import com.smartgarden.backend.dto.SensorSeriesPoint;
import com.smartgarden.backend.dto.SensorStatisticsResponse;
import com.smartgarden.backend.dto.SensorSummary;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.SensorStatisticsRepository;
import com.smartgarden.backend.service.SensorStatisticsService;
import com.smartgarden.backend.service.DeviceRegistry;
import com.smartgarden.backend.util.DateRange;
import com.smartgarden.backend.util.DateRangeResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
public class SensorStatisticsServiceImpl implements SensorStatisticsService {

	private final SensorStatisticsRepository repository;
	private final DateRangeResolver rangeResolver;
	private final StatisticsProperties properties;
	private final ZoneId zone;
	private final DeviceRegistry registry;

	public SensorStatisticsServiceImpl(
			SensorStatisticsRepository repository,
			DateRangeResolver rangeResolver,
			StatisticsProperties properties,
			ZoneId zone, DeviceRegistry registry) {
		this.repository = repository;
		this.rangeResolver = rangeResolver;
		this.properties = properties;
		this.zone = zone;
		this.registry = registry;
	}

	@Override
	@Transactional(readOnly = true)
	public SensorStatisticsResponse getStatistics(String deviceId, LocalDate from, LocalDate to, Granularity requested) {
		String target = registry.scope(deviceId);
		DateRange range = rangeResolver.resolve(from, to);
		Granularity granularity = chooseGranularity(range, requested);

		Object[] summaryRow = repository.summary(target, range.start(), range.end());
		SensorSummary summary = new SensorSummary(
				metric(summaryRow, 0),
				metric(summaryRow, 3),
				metric(summaryRow, 6),
				metric(summaryRow, 9));
		long sampleCount = toLong(summaryRow[12]);

		List<SensorSeriesPoint> series = repository
				.series(target, range.start(), range.end(), granularity, zone.getId()).stream()
				.map(row -> new SensorSeriesPoint(
						Instant.ofEpochSecond(toLong(row[0])),
						round(row[1]), round(row[2]), round(row[3]), round(row[4]),
						toLong(row[5])))
				.toList();

		return new SensorStatisticsResponse(
				range.from(), range.to(), zone.getId(), granularity, sampleCount, summary, series);
	}

	private Granularity chooseGranularity(DateRange range, Granularity requested) {
		if (requested == null) {
			return range.days() <= properties.autoHourlyMaxDays() ? Granularity.HOUR : Granularity.DAY;
		}
		if (requested == Granularity.HOUR && range.days() > properties.hourlyMaxDays()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "GRANULARITY_TOO_FINE",
					"Gom theo giờ chỉ dùng được cho khoảng tối đa " + properties.hourlyMaxDays() + " ngày.");
		}
		return requested;
	}

	private MetricSummary metric(Object[] row, int offset) {
		return new MetricSummary(round(row[offset]), round(row[offset + 1]), round(row[offset + 2]));
	}

	private Double round(Object value) {
		if (value == null) {
			return null;
		}
		double number = ((Number) value).doubleValue();
		return Math.round(number * 100.0) / 100.0;
	}

	private long toLong(Object value) {
		return value == null ? 0L : ((Number) value).longValue();
	}
}
