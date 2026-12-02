package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleEnabledRequest;
import com.smartgarden.backend.dto.UpdateScheduleRequest;
import com.smartgarden.backend.service.WateringScheduleService;
import com.smartgarden.backend.service.ZoneAccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api/schedules")
public class WateringScheduleController {

	private final ZoneAccessService access;

	private final WateringScheduleService scheduleService;

	public WateringScheduleController(ZoneAccessService access, WateringScheduleService scheduleService) {
		this.access = access;
		this.scheduleService = scheduleService;
	}

	@GetMapping
	public List<ScheduleResponse> list(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		access.requireOwnedZone(zoneId, userId);
		return scheduleService.list(zoneId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public List<ScheduleResponse> create(@CurrentUserId Long userId,
			@RequestBody @Valid CreateScheduleRequest request) {
		access.requireOwnedZone(request.zoneId(), userId);
		return scheduleService.create(request.zoneId(), request);
	}

	@PutMapping
	public ScheduleResponse update(@CurrentUserId Long userId, @RequestBody @Valid UpdateScheduleRequest request) {
		access.requireOwnedZone(request.zoneId(), userId);
		return scheduleService.update(request.zoneId(), request.scheduleId(), request);
	}

	@PatchMapping("/enabled")
	public ScheduleResponse setEnabled(@CurrentUserId Long userId,
			@RequestBody @Valid UpdateScheduleEnabledRequest request) {
		access.requireOwnedZone(request.zoneId(), userId);
		return scheduleService.setEnabled(request.zoneId(), request.scheduleId(), request.enabled());
	}

	@PatchMapping("/all/enabled")
	public Map<String, Integer> setAllEnabled(@CurrentUserId Long userId,
			@RequestBody @Valid UpdateAllSchedulesEnabledRequest request) {
		access.requireOwnedZone(request.zoneId(), userId);
		return Map.of("updated", scheduleService.setAllEnabled(request.zoneId(), request.enabled()));
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId, @RequestParam @Positive Long scheduleId) {
		access.requireOwnedZone(zoneId, userId);
		scheduleService.delete(zoneId, scheduleId);
	}

	@DeleteMapping("/all")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteAll(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		access.requireOwnedZone(zoneId, userId);
		scheduleService.deleteAll(zoneId);
	}

	@GetMapping("/next")
	public ResponseEntity<NextWateringResponse> next(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		access.requireOwnedZone(zoneId, userId);
		return scheduleService.findNext(zoneId)
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.noContent().build());
	}

	@PostMapping("/next/skip")
	public NextWateringResponse skipNext(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
		access.requireOwnedZone(zoneId, userId);
		return scheduleService.skipNext(zoneId);
	}

	@DeleteMapping("/skip")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void clearSkip(
			@CurrentUserId Long userId, @RequestParam @Positive Long zoneId,
			@RequestParam @Positive Long scheduleId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		access.requireOwnedZone(zoneId, userId);
		scheduleService.clearSkip(zoneId, scheduleId, date);
	}

	public record UpdateAllSchedulesEnabledRequest(@NotNull @Positive Long zoneId, @NotNull Boolean enabled) {}
}
