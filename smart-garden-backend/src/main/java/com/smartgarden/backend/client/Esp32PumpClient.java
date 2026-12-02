package com.smartgarden.backend.client;

import com.smartgarden.backend.config.Esp32Properties;
import com.smartgarden.backend.dto.Esp32PumpStatusDto;
import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.service.DeviceNetwork;
import org.springframework.beans.factory.annotation.Value;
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

import java.time.Clock;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class Esp32PumpClient {

	private static final Logger log = LoggerFactory.getLogger(Esp32PumpClient.class);

	private final RestTemplate restTemplate;
	private final Clock clock;
	private final long onlineSeconds;
	private final String apiKey;
	private final ConcurrentHashMap<Long, ReentrantLock> locks = new ConcurrentHashMap<>();

	public Esp32PumpClient(
			@Qualifier("esp32RestTemplate") RestTemplate restTemplate,
			Esp32Properties properties, Clock clock, @Value("${devices.online-seconds}") long onlineSeconds) {
		this.restTemplate = restTemplate;
		this.clock = clock;
		this.onlineSeconds = onlineSeconds;
		this.apiKey = properties.apiKey();
	}

	public Esp32Result getStatus(Device device) {
		return call(device, HttpMethod.GET, "/api/pump");
	}

	public Esp32Result turnOn(Device device) {
		return call(device, HttpMethod.POST, "/api/pump/on");
	}

	public Esp32Result turnOff(Device device) {
		return call(device, HttpMethod.POST, "/api/pump/off");
	}

	public Esp32Result setAutomatic(Device device) {
		return call(device, HttpMethod.POST, "/api/pump/auto");
	}

	private Esp32Result call(Device device, HttpMethod method, String path) {
		String ip = device.getLastIp();
		if (!DeviceNetwork.isLanAddress(ip) || !DeviceNetwork.isOnline(device, clock.instant(), onlineSeconds)) {
			return Esp32Result.unreachable("ESP32 is offline or has no LAN address");
		}
		HttpHeaders headers = new HttpHeaders();
		headers.setAccept(List.of(MediaType.APPLICATION_JSON));
		if (apiKey != null && !apiKey.isBlank()) {
			headers.set("X-API-Key", apiKey);
		}

		ReentrantLock lock = locks.computeIfAbsent(device.getId(), ignored -> new ReentrantLock());
		lock.lock();
		try {
			ResponseEntity<Esp32PumpStatusDto> response = restTemplate.exchange(
					"http://" + ip + path, method, new HttpEntity<>(headers), Esp32PumpStatusDto.class);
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
