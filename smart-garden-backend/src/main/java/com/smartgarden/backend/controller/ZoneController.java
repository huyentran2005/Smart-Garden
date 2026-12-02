package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.service.ZoneService;
import com.smartgarden.backend.service.ZoneService.ZoneResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/zones")
public class ZoneController {

    private final ZoneService zones;

    public ZoneController(ZoneService zones) {
        this.zones = zones;
    }

    @GetMapping(params = "!zoneId")
    public List<ZoneResponse> list(@CurrentUserId Long userId) {
        return zones.list(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ZoneResponse create(@CurrentUserId Long userId, @Valid @RequestBody CreateZoneRequest request) {
        return zones.create(userId, request.deviceId(), request.name(), request.latitude(),
                request.longitude(), request.note());
    }

    @GetMapping(params = "zoneId")
    public ZoneResponse get(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
        return zones.get(userId, zoneId);
    }

    @PutMapping
    public ZoneResponse update(@CurrentUserId Long userId, @Valid @RequestBody UpdateZoneRequest request) {
        return zones.update(userId, request.zoneId(), request.name(), request.note());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@CurrentUserId Long userId, @RequestParam @Positive Long zoneId) {
        zones.delete(userId, zoneId);
    }

    public record CreateZoneRequest(@NotBlank @Size(max = 100) String name, @NotNull @Positive Long deviceId,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude, @Size(max = 500) String note) {}

    public record UpdateZoneRequest(@NotNull @Positive Long zoneId, @NotBlank @Size(max = 100) String name, @Size(max = 500) String note) {}
}
