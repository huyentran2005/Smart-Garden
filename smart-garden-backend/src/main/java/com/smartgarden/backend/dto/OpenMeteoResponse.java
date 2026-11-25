package com.smartgarden.backend.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OpenMeteoResponse(Current current, Hourly hourly, Daily daily) {

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Current(
			String time,
			@JsonProperty("temperature_2m") Double temperature,
			@JsonProperty("relative_humidity_2m") Double humidity,
			Double precipitation,
			@JsonProperty("weather_code") Double weatherCode) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Hourly(
			List<String> time,
			@JsonProperty("temperature_2m") List<Double> temperature,
			@JsonProperty("precipitation_probability") List<Double> precipitationProbability,
			List<Double> precipitation,
			@JsonProperty("weather_code") List<Double> weatherCode) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Daily(
			List<String> time,
			@JsonProperty("weather_code") List<Double> weatherCode,
			@JsonProperty("temperature_2m_max") List<Double> temperatureMax,
			@JsonProperty("temperature_2m_min") List<Double> temperatureMin,
			@JsonProperty("precipitation_probability_max") List<Double> precipitationProbabilityMax,
			@JsonProperty("precipitation_sum") List<Double> precipitationSum) {
	}
}
