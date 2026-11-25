package com.smartgarden.backend.mapper;

import com.smartgarden.backend.dto.ThingSpeakFeedDto;
import com.smartgarden.backend.entity.SensorReading;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class ThingSpeakFeedMapper {

	public SensorReading toEntity(ThingSpeakFeedDto feed) {
		if (feed == null || feed.entryId() == null || feed.createdAt() == null) {
			throw new IllegalArgumentException("ThingSpeak feed must contain entry_id and created_at");
		}

		return new SensorReading(
				feed.entryId(), Instant.parse(feed.createdAt()),
				parseDouble(feed.field1()), parseDouble(feed.field2()),
				parseDouble(feed.field3()), parseDouble(feed.field4()),
				parseShort(feed.field5()), parseShort(feed.field6()));
	}

	private Double parseDouble(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return Double.valueOf(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private Short parseShort(String value) {
		Double number = parseDouble(value);
		return number == null ? null : (short) Math.round(number);
	}
}
