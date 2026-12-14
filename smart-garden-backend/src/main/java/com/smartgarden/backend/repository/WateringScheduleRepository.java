package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.WateringSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.time.LocalTime;

public interface WateringScheduleRepository extends JpaRepository<WateringSchedule, Long> {

	List<WateringSchedule> findAllByDeviceIdAndArchivedGardenIdIsNullOrderByDayOfWeekAscStartTimeAsc(String deviceId);

	List<WateringSchedule> findByDeviceIdAndDayOfWeekAndArchivedGardenIdIsNull(String deviceId, Integer dayOfWeek);

	List<WateringSchedule> findByDeviceIdAndEnabledTrueAndArchivedGardenIdIsNull(String deviceId);

	List<WateringSchedule> findByDeviceIdIsNotNullAndEnabledTrueAndDayOfWeekAndArchivedGardenIdIsNull(Integer dayOfWeek);

	Optional<WateringSchedule> findByIdAndDeviceIdAndArchivedGardenIdIsNull(Long id, String deviceId);

	@Query("""
			SELECT s.deviceId FROM WateringSchedule s
			WHERE s.id = :id AND s.archivedGardenId IS NULL AND EXISTS (
				SELECT d.deviceId FROM Device d WHERE d.deviceId = s.deviceId AND d.ownerId = :ownerId
			)
			""")
	Optional<String> findOwnedDeviceId(Long id, Long ownerId);

	@Modifying
	@Query("DELETE FROM WateringSchedule s WHERE s.deviceId IS NOT DISTINCT FROM :deviceId AND s.archivedGardenId IS NULL")
	void deleteAllForDevice(@Param("deviceId") String deviceId);

	@Modifying(clearAutomatically = true)
	@Query("UPDATE WateringSchedule s SET s.enabled = :enabled, s.updatedAt = :now "
			+ "WHERE s.id = :id AND s.deviceId IS NOT DISTINCT FROM :deviceId "
			+ "AND s.archivedGardenId IS NULL AND s.enabled <> :enabled")
	void updateEnabled(@Param("id") Long id, @Param("deviceId") String deviceId,
			@Param("enabled") boolean enabled, @Param("now") Instant now);

	@Modifying(clearAutomatically = true)
	@Query("UPDATE WateringSchedule s SET s.enabled = :enabled, s.updatedAt = :now "
			+ "WHERE s.deviceId IS NOT DISTINCT FROM :deviceId AND s.archivedGardenId IS NULL AND s.enabled <> :enabled")
	int updateAllEnabled(@Param("deviceId") String deviceId, @Param("enabled") boolean enabled, @Param("now") Instant now);

	@Modifying
	@Query("""
			UPDATE WateringSchedule s SET s.enabled = false, s.archivedGardenId = :gardenId, s.updatedAt = :now
			WHERE s.deviceId = :deviceId AND s.archivedGardenId IS NULL
			""")
	void archiveForGarden(String deviceId, Long gardenId, Instant now);

	@Transactional
	@Modifying(clearAutomatically = true)
	@Query("UPDATE WateringSchedule s SET s.lastTriggeredOn = :date "
			+ "WHERE s.id = :id AND s.enabled = true AND s.archivedGardenId IS NULL "
			+ "AND s.dayOfWeek = :day AND s.startTime = :start "
			+ "AND (s.lastTriggeredOn IS NULL OR s.lastTriggeredOn < :date)")
	int claimTrigger(@Param("id") Long id, @Param("date") LocalDate date, @Param("day") int day,
			@Param("start") LocalTime start);
}
