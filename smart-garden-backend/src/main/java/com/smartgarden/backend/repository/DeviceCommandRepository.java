package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.DeviceCommand;
import com.smartgarden.backend.entity.DeviceCommand.State;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DeviceCommandRepository extends JpaRepository<DeviceCommand, String> {
	Optional<DeviceCommand> findByDeviceIdAndCommandId(String deviceId, String commandId);
	Optional<DeviceCommand> findFirstByDeviceIdOrderByCreatedAtDesc(String deviceId);
	Optional<DeviceCommand> findFirstByDeviceIdAndStateIn(String deviceId, Collection<State> states);
	List<DeviceCommand> findTop32ByStateInAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
			Collection<State> states, Instant now);
}
