package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.SensorReading;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SensorReadingRepository extends JpaRepository<SensorReading, Long> {

	Optional<SensorReading> findTopByDeviceIdOrderByRecordedAtDescEntryIdDesc(String deviceId);

	List<SensorReading> findByDeviceIdAndRecordedAtLessThanOrderByRecordedAtDescEntryIdDesc(
			String deviceId, Instant before, Pageable pageable);

	Optional<SensorReading> findTopByDeviceIdAndRecordedAtGreaterThanEqualOrderByRecordedAtDescEntryIdDesc(
			String deviceId, Instant from);

	@Modifying
	@Transactional
	@Query("DELETE FROM SensorReading r WHERE r.recordedAt < :cutoff")
	int deleteRecordedBefore(@Param("cutoff") Instant cutoff);

	@Query("""
			SELECT r FROM SensorReading r
			WHERE r.recordedAt < :before AND EXISTS (
				SELECT a.id FROM GardenDeviceAssignment a
				WHERE a.gardenId = :gardenId AND a.deviceId = r.deviceId
				AND r.recordedAt >= a.startedAt AND (a.endedAt IS NULL OR r.recordedAt < a.endedAt)
			)
			ORDER BY r.recordedAt DESC, r.entryId DESC
			""")
	List<SensorReading> findGardenHistory(Long gardenId, Instant before, Pageable pageable);
}
