package com.smartgarden.backend.dto;

import com.smartgarden.backend.entity.WateringSource;

public record SourceStat(WateringSource source, long count, long totalSeconds) {
}
