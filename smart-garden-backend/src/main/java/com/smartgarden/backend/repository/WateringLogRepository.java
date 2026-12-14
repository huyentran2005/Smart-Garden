package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.WateringLog;
import com.smartgarden.backend.entity.WateringStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WateringLogRepository extends JpaRepository<WateringLog, Long> {

	Optional<WateringLog> findFirstByDeviceIdAndStatus(String deviceId, WateringStatus status);

	List<WateringLog> findByDeviceIdIsNotNullAndStatusAndStartedAtBefore(WateringStatus status, Instant before);

	boolean existsByCommandId(String commandId);

	List<WateringLog> findByDeviceIdAndStartedAtGreaterThanEqualAndStartedAtLessThanAndStatusIn(
			String deviceId, Instant from, Instant to, Collection<WateringStatus> statuses);

	@Query(value = """
			SELECT r.* FROM watering_log r
			LEFT JOIN device_command c ON c.command_id = r.command_id
			WHERE r.started_at < :before AND EXISTS (
				SELECT 1 FROM garden_device_assignment a
				WHERE a.garden_id = :gardenId AND a.device_id = r.device_id
				AND COALESCE(c.created_at, r.started_at) >= a.started_at
				AND (a.ended_at IS NULL OR COALESCE(c.created_at, r.started_at) < a.ended_at)
			)
			ORDER BY r.started_at DESC, r.id DESC
			""", nativeQuery = true)
	List<WateringLog> findGardenHistory(Long gardenId, Instant before, Pageable pageable);
}
