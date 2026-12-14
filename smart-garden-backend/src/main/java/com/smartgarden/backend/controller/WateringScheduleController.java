package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleEnabledRequest;
import com.smartgarden.backend.dto.UpdateScheduleRequest;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.service.GardenService;
import com.smartgarden.backend.service.WateringScheduleService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@Transactional
@RequestMapping({"/api/schedules", "/api/devices/{deviceId}/schedules", "/api/gardens/{gardenId}/schedules"})
public class WateringScheduleController {

	private final WateringScheduleService scheduleService;
	private final GardenService gardens;

	public WateringScheduleController(WateringScheduleService scheduleService, GardenService gardens) {
		this.scheduleService = scheduleService;
		this.gardens = gardens;
	}

	@GetMapping
	public List<ScheduleResponse> list(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user) {
		return scheduleService.list(device(path, user));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public List<ScheduleResponse> create(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user,
			@RequestBody @Valid CreateScheduleRequest request) {
		return scheduleService.create(device(path, user), request);
	}

	@PutMapping("/{id}")
	public ScheduleResponse update(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user,
			@PathVariable Long id, @RequestBody @Valid UpdateScheduleRequest request) {
		return scheduleService.update(scheduleDevice(path, user, id), id, request);
	}

	@PatchMapping("/{id}/enabled")
	public ScheduleResponse setEnabled(
			@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user,
			@PathVariable Long id, @RequestBody @Valid UpdateScheduleEnabledRequest request) {
		return scheduleService.setEnabled(scheduleDevice(path, user, id), id, request.enabled());
	}

	@PatchMapping("/enabled")
	public Map<String, Integer> setAllEnabled(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user,
			@RequestBody @Valid UpdateScheduleEnabledRequest request) {
		return Map.of("updated", scheduleService.setAllEnabled(device(path, user), request.enabled()));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user, @PathVariable Long id) {
		scheduleService.delete(scheduleDevice(path, user, id), id);
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteAll(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user) {
		scheduleService.deleteAll(device(path, user));
	}

	@GetMapping("/next")
	public ResponseEntity<NextWateringResponse> next(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user) {
		return scheduleService.findNext(device(path, user))
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.noContent().build());
	}

	@PostMapping("/next/skip")
	public NextWateringResponse skipNext(@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user) {
		return scheduleService.skipNext(device(path, user));
	}

	@DeleteMapping("/{id}/skip")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void clearSkip(
			@PathVariable Map<String, String> path, @AuthenticationPrincipal Jwt user,
			@PathVariable Long id,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		scheduleService.clearSkip(scheduleDevice(path, user, id), id, date);
	}

	private String scheduleDevice(Map<String, String> path, Jwt user, Long scheduleId) {
		if (path.containsKey("gardenId") || path.containsKey("deviceId")) return device(path, user);
		return scheduleService.ownedDeviceForSchedule(scheduleId, Long.valueOf(user.getSubject()));
	}

	private String device(Map<String, String> path, Jwt user) {
		String gardenId = path.get("gardenId");
		if (gardenId == null) return path.get("deviceId");
		Long id;
		try {
			id = Long.valueOf(gardenId);
		} catch (IllegalArgumentException e) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_GARDEN_ID", "Invalid garden ID");
		}
		return gardens.lockDeviceForGarden(Long.valueOf(user.getSubject()), id);
	}
}
