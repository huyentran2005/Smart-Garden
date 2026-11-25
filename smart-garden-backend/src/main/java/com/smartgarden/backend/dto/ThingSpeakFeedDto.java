package com.smartgarden.backend.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ThingSpeakFeedDto(
		@JsonProperty("entry_id") Long entryId,
		@JsonProperty("created_at") String createdAt,
		String field1,
		String field2,
		String field3,
		String field4,
		String field5,
		String field6) {
}
