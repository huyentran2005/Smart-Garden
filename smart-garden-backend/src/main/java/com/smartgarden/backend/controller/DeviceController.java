package com.smartgarden.backend.controller;

import com.smartgarden.backend.config.CurrentUserId;
import com.smartgarden.backend.service.DeviceService;
import com.smartgarden.backend.service.DeviceService.DeviceResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final DeviceService devices;

    public DeviceController(DeviceService devices) {
        this.devices = devices;
    }

    @GetMapping
    public List<DeviceResponse> list(@CurrentUserId Long userId) {
        return devices.list(userId);
    }

    @PostMapping("/claim")
    @ResponseStatus(HttpStatus.CREATED)
    public DeviceResponse claim(@CurrentUserId Long userId, @Valid @RequestBody ClaimRequest request) {
        return devices.claim(userId, request.hardwareId(), request.claimCode(), request.displayName());
    }

    @PatchMapping
    public DeviceResponse rename(@CurrentUserId Long userId, @Valid @RequestBody RenameRequest request) {
        return devices.rename(userId, request.deviceId(), request.displayName());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unclaim(@CurrentUserId Long userId, @RequestParam @Positive Long deviceId) {
        devices.unclaim(userId, deviceId);
    }

    public record ClaimRequest(
            @NotBlank @Pattern(regexp = DeviceService.HARDWARE_ID_PATTERN) String hardwareId,
            @NotBlank @Size(max = 32) String claimCode,
            @NotBlank @Size(max = 100) String displayName) {

        public ClaimRequest {
            hardwareId = hardwareId == null ? null : hardwareId.strip().toUpperCase(Locale.ROOT);
            claimCode = claimCode == null ? null : claimCode.strip();
        }

        @Override
        public String toString() {
            return "ClaimRequest[hardwareId=" + hardwareId + "]";
        }
    }

    public record RenameRequest(@NotNull @Positive Long deviceId, @NotBlank @Size(max = 100) String displayName) {}
}
