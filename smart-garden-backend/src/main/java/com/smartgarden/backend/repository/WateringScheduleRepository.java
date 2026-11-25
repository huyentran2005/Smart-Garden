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

public interface WateringScheduleRepository extends JpaRepository<WateringSchedule, Long> {

	List<WateringSchedule> findAllByOrderByDayOfWeekAscStartTimeAsc();

	List<WateringSchedule> findByDayOfWeek(Integer dayOfWeek);

	List<WateringSchedule> findByEnabledTrue();

	List<WateringSchedule> findByEnabledTrueAndDayOfWeek(Integer dayOfWeek);

	@Modifying(clearAutomatically = true)
	@Query("UPDATE WateringSchedule s SET s.enabled = :enabled, s.updatedAt = :now "
			+ "WHERE s.id = :id AND s.enabled <> :enabled")
	void updateEnabled(@Param("id") Long id, @Param("enabled") boolean enabled, @Param("now") Instant now);

	@Modifying(clearAutomatically = true)
	@Query("UPDATE WateringSchedule s SET s.enabled = :enabled, s.updatedAt = :now "
			+ "WHERE s.enabled <> :enabled")
	int updateAllEnabled(@Param("enabled") boolean enabled, @Param("now") Instant now);

	@Transactional
	@Modifying(clearAutomatically = true)
	@Query("UPDATE WateringSchedule s SET s.lastTriggeredOn = :date "
			+ "WHERE s.id = :id AND s.enabled = true AND (s.lastTriggeredOn IS NULL OR s.lastTriggeredOn < :date)")
	int claimTrigger(@Param("id") Long id, @Param("date") LocalDate date);
}
