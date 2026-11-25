package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.config.WeatherProperties;
import com.smartgarden.backend.dto.OpenMeteoResponse;
import com.smartgarden.backend.dto.WeatherForecastResponse;
import com.smartgarden.backend.dto.WeatherForecastResponse.CurrentWeather;
import com.smartgarden.backend.dto.WeatherForecastResponse.DailyForecast;
import com.smartgarden.backend.dto.WeatherForecastResponse.HourlyForecast;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.service.WeatherService;
import com.smartgarden.backend.util.WeatherCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Service
public class WeatherServiceImpl implements WeatherService {

	private static final Logger log = LoggerFactory.getLogger(WeatherServiceImpl.class);

	private static final Duration RETRY_BACKOFF = Duration.ofMinutes(1);
	private static final String ATTRIBUTION = "Weather data by Open-Meteo.com (https://open-meteo.com)";
	private static final String HOURLY_VARIABLES =
			"temperature_2m,precipitation_probability,precipitation,weather_code";
	private static final String DAILY_VARIABLES =
			"weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum";
	private static final String CURRENT_VARIABLES =
			"temperature_2m,relative_humidity_2m,precipitation,weather_code";

	private record CachedForecast(OpenMeteoResponse data, Instant fetchedAt) {
	}

	private final RestTemplate restTemplate;
	private final WeatherProperties properties;
	private final Clock clock;
	private final ZoneId weatherZone;

	private volatile CachedForecast cache;
	private volatile Instant retryAfter;

	public WeatherServiceImpl(
			@Qualifier("weatherRestTemplate") RestTemplate restTemplate,
			WeatherProperties properties,
			Clock clock) {
		this.restTemplate = restTemplate;
		this.properties = properties;
		this.clock = clock;
		this.weatherZone = ZoneId.of(properties.timezone());
	}

	@Override
	public WeatherForecastResponse getForecast(int hours) {
		boolean stale = false;
		CachedForecast snapshot = cache;
		Instant now = clock.instant();

		if (snapshot == null || isExpired(snapshot, now)) {
			synchronized (this) {
				snapshot = cache;
				if (snapshot == null || isExpired(snapshot, now)) {
					if (retryAfter != null && now.isBefore(retryAfter)) {
						stale = true;
					} else {
						try {
							snapshot = new CachedForecast(fetch(), now);
							cache = snapshot;
							retryAfter = null;
						} catch (RuntimeException e) {
							log.warn("Open-Meteo request failed: {}", e.getMessage());
							retryAfter = now.plus(RETRY_BACKOFF);
							stale = true;
						}
					}
					if (stale && snapshot == null) {
						throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WEATHER_UNAVAILABLE",
								"Chưa lấy được dự báo thời tiết, vui lòng thử lại sau.");
					}
				}
			}
		}
		return toResponse(snapshot, hours, stale);
	}

	private boolean isExpired(CachedForecast cached, Instant now) {
		return Duration.between(cached.fetchedAt(), now).compareTo(properties.cacheTtl()) >= 0;
	}

	private OpenMeteoResponse fetch() {
		URI uri = UriComponentsBuilder.fromUriString(properties.baseUrl())
				.queryParam("latitude", properties.latitude())
				.queryParam("longitude", properties.longitude())
				.queryParam("current", CURRENT_VARIABLES)
				.queryParam("hourly", HOURLY_VARIABLES)
				.queryParam("daily", DAILY_VARIABLES)
				.queryParam("timezone", properties.timezone())
				.queryParam("forecast_days", properties.forecastDays())
				.build()
				.encode()
				.toUri();

		try {
			OpenMeteoResponse response = restTemplate.getForObject(uri, OpenMeteoResponse.class);
			if (response == null || response.hourly() == null || response.hourly().time() == null) {
				throw new IllegalStateException("Open-Meteo returned an empty forecast");
			}
			return response;
		} catch (RestClientException e) {
			throw new IllegalStateException("Open-Meteo call failed: " + e.getMessage(), e);
		}
	}


	private WeatherForecastResponse toResponse(CachedForecast cached, int hours, boolean stale) {
		OpenMeteoResponse data = cached.data();
		return new WeatherForecastResponse(
				properties.locationName(),
				properties.latitude(),
				properties.longitude(),
				cached.fetchedAt(),
				stale,
				toCurrent(data.current()),
				toHourly(data.hourly(), hours),
				toDaily(data.daily()),
				ATTRIBUTION);
	}

	private CurrentWeather toCurrent(OpenMeteoResponse.Current current) {
		if (current == null) {
			return null;
		}
		Integer code = toInt(current.weatherCode());
		return new CurrentWeather(
				parseTime(current.time()), current.temperature(), current.humidity(),
				current.precipitation(), code, WeatherCodes.describe(code));
	}

	private List<HourlyForecast> toHourly(OpenMeteoResponse.Hourly hourly, int hours) {
		List<HourlyForecast> result = new ArrayList<>();
		Instant from = clock.instant().truncatedTo(ChronoUnit.HOURS);
		for (int i = 0; i < hourly.time().size() && result.size() < hours; i++) {
			Instant time = parseTime(hourly.time().get(i));
			if (time.isBefore(from)) {
				continue;
			}
			Integer code = toInt(at(hourly.weatherCode(), i));
			result.add(new HourlyForecast(
					time,
					at(hourly.temperature(), i),
					toInt(at(hourly.precipitationProbability(), i)),
					at(hourly.precipitation(), i),
					code,
					WeatherCodes.describe(code)));
		}
		return result;
	}

	private List<DailyForecast> toDaily(OpenMeteoResponse.Daily daily) {
		List<DailyForecast> result = new ArrayList<>();
		if (daily == null || daily.time() == null) {
			return result;
		}
		for (int i = 0; i < daily.time().size(); i++) {
			Integer code = toInt(at(daily.weatherCode(), i));
			result.add(new DailyForecast(
					LocalDate.parse(daily.time().get(i)),
					at(daily.temperatureMax(), i),
					at(daily.temperatureMin(), i),
					toInt(at(daily.precipitationProbabilityMax(), i)),
					at(daily.precipitationSum(), i),
					code,
					WeatherCodes.describe(code)));
		}
		return result;
	}

	private Instant parseTime(String time) {
		if (time == null) {
			return null;
		}
		return LocalDateTime.parse(time).atZone(weatherZone).toInstant();
	}

	private static Double at(List<Double> values, int index) {
		return values != null && index < values.size() ? values.get(index) : null;
	}

	private static Integer toInt(Double value) {
		return value == null ? null : (int) Math.round(value);
	}
}
