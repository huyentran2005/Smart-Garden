package com.smartgarden.backend.service;

import com.smartgarden.backend.entity.SensorReading;

import java.util.List;

public interface ThingSpeakService {

	List<SensorReading> fetchLatestReadings();

	List<SensorReading> fetchAndPersistLatestReadings();
}
