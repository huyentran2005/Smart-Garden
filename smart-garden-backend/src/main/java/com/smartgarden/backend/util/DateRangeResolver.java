package com.smartgarden.backend.util;

import com.smartgarden.backend.config.StatisticsProperties;
import com.smartgarden.backend.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Component
public class DateRangeResolver {

	private final ZoneId zone;
	private final StatisticsProperties properties;

	public DateRangeResolver(ZoneId zone, StatisticsProperties properties) {
		this.zone = zone;
		this.properties = properties;
	}

	public DateRange resolve(LocalDate from, LocalDate to) {
		if (to.isBefore(from)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE",
					"Ngày kết thúc (to) phải sau hoặc bằng ngày bắt đầu (from).");
		}
		long days = ChronoUnit.DAYS.between(from, to) + 1;
		if (days > properties.maxRangeDays()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "RANGE_TOO_LARGE",
					"Chỉ được chọn tối đa " + properties.maxRangeDays() + " ngày mỗi lần.");
		}
		return new DateRange(
				from, to, (int) days,
				from.atStartOfDay(zone).toInstant(),
				to.plusDays(1).atStartOfDay(zone).toInstant());
	}
}
