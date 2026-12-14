package com.smartgarden.backend.service;

import com.smartgarden.backend.entity.Device;
import com.smartgarden.backend.exception.ApiException;
import com.smartgarden.backend.repository.AppUserRepository;
import com.smartgarden.backend.repository.DeviceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;

@Service
public class DeviceRegistry {
	private static final Pattern DEVICE_ID = Pattern.compile("[A-Za-z0-9_-]{1,32}");
	private final DeviceRepository devices;
	private final AppUserRepository users;
	private final Clock clock;
	private final String defaultId;

	public DeviceRegistry(DeviceRepository devices, AppUserRepository users, Clock clock,
			@Value("${app.default-device-id:}") String defaultId) {
		this.devices = devices;
		this.users = users;
		this.clock = clock;
		this.defaultId = defaultId;
	}

	public static boolean validId(String id) {
		return id != null && DEVICE_ID.matcher(id).matches();
	}

	@Transactional
	public Device register(String id, String name, Long ownerId) {
		validate(id);
		if (!users.existsById(ownerId)) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Tài khoản không còn tồn tại.");
		}
		if (devices.insert(id, name.strip(), clock.instant(), ownerId) == 0) {
			throw new ApiException(HttpStatus.CONFLICT, "DEVICE_ALREADY_REGISTERED", "Mã ESP32 này đã được đăng ký.");
		}
		return require(id);
	}

	public List<Device> listOwned(Long ownerId) {
		return devices.findByOwnerIdOrderByDeviceId(ownerId);
	}

	public void requireOwned(String id, Long ownerId) {
		String selected = selectedId(id);
		if (selected == null) {
			throw new ApiException(HttpStatus.FORBIDDEN, "DEVICE_REQUIRED", "Chọn một khu hoặc một ESP32 thuộc tài khoản.");
		}
		if (!ownerId.equals(require(selected).getOwnerId())) {
			throw notFound();
		}
	}

	public Device require(String id) {
		validate(id);
		return devices.findById(id).orElseThrow(DeviceRegistry::notFound);
	}

	public String scope(String id) {
		String selected = selectedId(id);
		return selected == null ? null : require(selected).getDeviceId();
	}

	private String selectedId(String id) {
		return id == null ? (defaultId.isBlank() ? null : defaultId) : id;
	}

	public String controlTarget(String id) {
		String selected = scope(id);
		if (selected == null) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DEFAULT_DEVICE_REQUIRED",
					"Configure SMART_GARDEN_DEFAULT_DEVICE_ID or use the device-specific API");
		}
		return selected;
	}

	public String lockScheduleTarget(String id) {
		String selected = scope(id);
		if (selected != null) devices.lockById(selected).orElseThrow(DeviceRegistry::notFound);
		return selected;
	}

	private void validate(String id) {
		if (!validId(id)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DEVICE_ID",
					"Use 1–32 letters, digits, hyphens or underscores");
		}
	}

	public static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "DEVICE_NOT_FOUND", "Device is not registered");
	}
}
