package com.smartgarden.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "watering")
public record WateringProperties(int misfireGraceSeconds) {
}
