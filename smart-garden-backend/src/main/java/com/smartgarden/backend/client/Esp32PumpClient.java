package com.smartgarden.backend.client;

import com.smartgarden.backend.config.Esp32Properties;
import com.smartgarden.backend.dto.Esp32PumpStatusDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class Esp32PumpClient {

	private static final Logger log = LoggerFactory.getLogger(Esp32PumpClient.class);

	private final RestTemplate restTemplate;
	private final String baseUrl;
	private final String apiKey;
	private final ReentrantLock lock = new ReentrantLock();

	public Esp32PumpClient(
			@Qualifier("esp32RestTemplate") RestTemplate restTemplate,
			Esp32Properties properties) {
		this.restTemplate = restTemplate;
		String url = properties.baseUrl() == null ? "" : properties.baseUrl().trim();
		this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
		this.apiKey = properties.apiKey();
	}

	public Esp32Result getStatus() {
		return call(HttpMethod.GET, "/api/pump");
	}

	public Esp32Result turnOn() {
		return call(HttpMethod.POST, "/api/pump/on");
	}

	public Esp32Result turnOff() {
		return call(HttpMethod.POST, "/api/pump/off");
	}

	public Esp32Result setAutomatic() {
		return call(HttpMethod.POST, "/api/pump/auto");
	}

	private Esp32Result call(HttpMethod method, String path) {
		HttpHeaders headers = new HttpHeaders();
		headers.setAccept(List.of(MediaType.APPLICATION_JSON));
		if (apiKey != null && !apiKey.isBlank()) {
			headers.set("X-API-Key", apiKey);
		}

		lock.lock();
		try {
			ResponseEntity<Esp32PumpStatusDto> response = restTemplate.exchange(
					baseUrl + path, method, new HttpEntity<>(headers), Esp32PumpStatusDto.class);
			Esp32PumpStatusDto body = response.getBody() != null
					? response.getBody()
					: new Esp32PumpStatusDto(null, null, null, null, null);
			Esp32Result result = new Esp32Result(true, response.getStatusCode().value(), body, null);
			log.debug("ESP32 {} {} -> {} {}", method, path, result.httpStatus(), body);
			return result;
		} catch (RestClientException e) {
			log.warn("ESP32 {} {} failed: {}", method, path, e.getMessage());
			return Esp32Result.unreachable(e.getMessage());
		} finally {
			lock.unlock();
		}
	}
}
