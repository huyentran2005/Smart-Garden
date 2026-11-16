package com.smartgarden.backend.dto;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ThingSpeakResponseDto(List<ThingSpeakFeedDto> feeds) {
}
