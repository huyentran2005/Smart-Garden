package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.ThingSpeakResponseDto;
import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.mapper.ThingSpeakFeedMapper;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.service.ThingSpeakService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Collections;
import java.util.List;

@Service
public class ThingSpeakServiceImpl implements ThingSpeakService {

	private final RestTemplate restTemplate;
	private final ThingSpeakFeedMapper feedMapper;
	private final SensorReadingRepository sensorReadingRepository;
	private final String feedsUrl;
	private final String channelId;
	private final String readApiKey;
	private final int results;

	public ThingSpeakServiceImpl(
			RestTemplate restTemplate,
			ThingSpeakFeedMapper feedMapper,
			SensorReadingRepository sensorReadingRepository,
			@Value("${thingspeak.feeds-url:https://api.thingspeak.com/channels/{channelId}/feeds.json}") String feedsUrl,
			@Value("${thingspeak.channel-id}") String channelId,
			@Value("${thingspeak.read-api-key:}") String readApiKey,
			@Value("${thingspeak.results:100}") int results) {
		this.restTemplate = restTemplate;
		this.feedMapper = feedMapper;
		this.sensorReadingRepository = sensorReadingRepository;
		this.feedsUrl = feedsUrl;
		this.channelId = channelId;
		this.readApiKey = readApiKey;
		this.results = results;
	}

	@Override
	public List<SensorReading> fetchLatestReadings() {
		UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromUriString(feedsUrl)
				.queryParam("results", results);

		if (readApiKey != null && !readApiKey.isBlank()) {
			uriBuilder.queryParam("api_key", readApiKey);
		}

		ThingSpeakResponseDto response = restTemplate.getForObject(
				uriBuilder.buildAndExpand(channelId).toUri(), ThingSpeakResponseDto.class);

		if (response == null || response.feeds() == null) {
			return Collections.emptyList();
		}

		return response.feeds().stream().map(feedMapper::toEntity).toList();
	}

	@Override
	public List<SensorReading> fetchAndPersistLatestReadings() {
		return sensorReadingRepository.saveAll(fetchLatestReadings());
	}
}
