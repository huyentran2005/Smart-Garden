package com.smartgarden.backend.service.impl;

import com.smartgarden.backend.dto.ThingSpeakFeedDto;
import com.smartgarden.backend.dto.ThingSpeakResponseDto;
import com.smartgarden.backend.entity.SensorReading;
import com.smartgarden.backend.mapper.ThingSpeakFeedMapper;
import com.smartgarden.backend.repository.SensorReadingRepository;
import com.smartgarden.backend.service.ThingSpeakService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ThingSpeakServiceImpl implements ThingSpeakService {

    private static final Logger log = LoggerFactory.getLogger(ThingSpeakServiceImpl.class);
    private static final DateTimeFormatter START_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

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
            @Value("${thingspeak.results:8000}") int results) {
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
        return fetch(null);
    }

    @Override
    public List<SensorReading> fetchAndPersistLatestReadings() {
        // DB trống: since = null, tự backfill toàn bộ (tối đa 'results' entry mới nhất)
        Instant since = sensorReadingRepository.findTopByOrderByRecordedAtDesc()
                .map(SensorReading::getRecordedAt)
                .orElse(null);

        List<SensorReading> fetched = fetch(since);
        if (fetched.isEmpty()) {
            return fetched;
        }

        Set<Long> existing = sensorReadingRepository
                .findAllById(fetched.stream().map(SensorReading::getEntryId).toList()).stream()
                .map(SensorReading::getEntryId)
                .collect(Collectors.toSet());

        List<SensorReading> fresh = fetched.stream()
                .filter(r -> !existing.contains(r.getEntryId()))
                .toList();

        return sensorReadingRepository.saveAll(fresh);
    }

    private List<SensorReading> fetch(Instant since) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("channelId", channelId);

        UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromUriString(feedsUrl)
                .queryParam("results", results);

        if (since != null) {
            uriBuilder.queryParam("start", "{start}");
            vars.put("start", START_FORMAT.format(since));
        }
        if (readApiKey != null && !readApiKey.isBlank()) {
            uriBuilder.queryParam("api_key", "{apiKey}");
            vars.put("apiKey", readApiKey);
        }

        ThingSpeakResponseDto response = restTemplate.getForObject(
                uriBuilder.buildAndExpand(vars).encode().toUri(), ThingSpeakResponseDto.class);

        if (response == null || response.feeds() == null) {
            return Collections.emptyList();
        }

        return response.feeds().stream()
                .map(this::mapOrSkip)
                .filter(Objects::nonNull)
                .toList();
    }

    private SensorReading mapOrSkip(ThingSpeakFeedDto feed) {
        try {
            return feedMapper.toEntity(feed);
        } catch (RuntimeException e) {
            log.warn("Skip invalid ThingSpeak feed: {}", e.getMessage());
            return null;
        }
    }
}