package com.smartgarden.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
@EnableConfigurationProperties({
		AppProperties.class,
		Esp32Properties.class,
		PumpProperties.class,
		WateringProperties.class,
		StatisticsProperties.class,
		WeatherProperties.class
})
public class PropertiesConfig {

	@Bean
	public Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	public ZoneId appZoneId(AppProperties properties) {
		return ZoneId.of(properties.timezone());
	}
}
