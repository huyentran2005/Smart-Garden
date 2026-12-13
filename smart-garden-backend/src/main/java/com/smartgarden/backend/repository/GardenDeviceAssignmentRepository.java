package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.GardenDeviceAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface GardenDeviceAssignmentRepository extends JpaRepository<GardenDeviceAssignment, Long> {
	Optional<GardenDeviceAssignment> findByGardenIdAndEndedAtIsNull(Long gardenId);

	Optional<GardenDeviceAssignment> findByDeviceIdAndEndedAtIsNull(String deviceId);

	@Query("""
			SELECT COUNT(a) > 0 FROM GardenDeviceAssignment a
			WHERE a.gardenId = :gardenId AND a.deviceId = :deviceId
			AND a.startedAt <= :createdAt AND (a.endedAt IS NULL OR :createdAt < a.endedAt)
			""")
	boolean containsCommand(Long gardenId, String deviceId, Instant createdAt);
}
