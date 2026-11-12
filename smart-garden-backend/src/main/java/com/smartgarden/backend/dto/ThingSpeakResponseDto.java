package com.smartgarden.backend.dto;

import java.util.List;

public record ThingSpeakResponseDto(List<ThingSpeakFeedDto> feeds) {
}
