package com.smartgarden.backend.controller;

import com.smartgarden.backend.dto.CreateScheduleRequest;
import com.smartgarden.backend.dto.NextWateringResponse;
import com.smartgarden.backend.dto.ScheduleResponse;
import com.smartgarden.backend.dto.UpdateScheduleEnabledRequest;
import com.smartgarden.backend.dto.UpdateScheduleRequest;
import com.smartgarden.backend.service.WateringScheduleService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
@RequestMapping("/api/schedules")
public class WateringScheduleController {

	private final WateringScheduleService scheduleService;

	public WateringScheduleController(WateringScheduleService scheduleService) {
		this.scheduleService = scheduleService;
	}

	@GetMapping
	public List<ScheduleResponse> list() {
		return scheduleService.list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public List<ScheduleResponse> create(@RequestBody @Valid CreateScheduleRequest request) {
		return scheduleService.create(request);
	}

	@PutMapping("/{id}")
	public ScheduleResponse update(@PathVariable Long id, @RequestBody @Valid UpdateScheduleRequest request) {
		return scheduleService.update(id, request);
	}

	@PatchMapping("/{id}/enabled")
	public ScheduleResponse setEnabled(
			@PathVariable Long id, @RequestBody @Valid UpdateScheduleEnabledRequest request) {
		return scheduleService.setEnabled(id, request.enabled());
	}

	@PatchMapping("/enabled")
	public Map<String, Integer> setAllEnabled(@RequestBody @Valid UpdateScheduleEnabledRequest request) {
		return Map.of("updated", scheduleService.setAllEnabled(request.enabled()));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable Long id) {
		scheduleService.delete(id);
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteAll() {
		scheduleService.deleteAll();
	}

	@GetMapping("/next")
	public ResponseEntity<NextWateringResponse> next() {
		return scheduleService.findNext()
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.noContent().build());
	}

	@PostMapping("/next/skip")
	public NextWateringResponse skipNext() {
		return scheduleService.skipNext();
	}

	@DeleteMapping("/{id}/skip")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void clearSkip(
			@PathVariable Long id,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		scheduleService.clearSkip(id, date);
	}
}
