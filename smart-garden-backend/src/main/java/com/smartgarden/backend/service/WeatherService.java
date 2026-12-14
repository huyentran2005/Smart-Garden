package com.smartgarden.backend.service;

import com.smartgarden.backend.dto.WeatherForecastResponse;

public interface WeatherService {

	WeatherForecastResponse getForecast(int hours);
}
