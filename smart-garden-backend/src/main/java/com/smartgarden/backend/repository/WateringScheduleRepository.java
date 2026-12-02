package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.WateringSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface WateringScheduleRepository extends JpaRepository<WateringSchedule, Long> {

    List<WateringSchedule> findByZoneIdOrderByDayOfWeekAscStartTimeAsc(Long zoneId);

    List<WateringSchedule> findByZoneIdAndDayOfWeek(Long zoneId, Integer dayOfWeek);

    List<WateringSchedule> findByZoneIdAndEnabledTrue(Long zoneId);

    List<WateringSchedule> findByEnabledTrueAndDayOfWeekOrderByStartTimeAscIdAsc(Integer dayOfWeek);

    Optional<WateringSchedule> findByIdAndZoneId(Long id, Long zoneId);

    @Modifying
    @Query("DELETE FROM WateringSchedule s WHERE s.zoneId = :zoneId")
    void deleteForZone(Long zoneId);

    @Modifying
    @Query("""
            UPDATE WateringSchedule s SET s.enabled = :enabled, s.updatedAt = :now
            WHERE s.zoneId = :zoneId AND (:id IS NULL OR s.id = :id) AND s.enabled <> :enabled
            """)
    int updateEnabled(Long zoneId, Long id, boolean enabled, Instant now);

    @Modifying
    @Query("""
            UPDATE WateringSchedule s SET s.lastTriggeredOn = :date
            WHERE s.id = :id AND s.dayOfWeek = :day AND s.startTime = :startTime
            AND s.durationSeconds = :duration AND s.enabled = true
            AND (s.lastTriggeredOn IS NULL OR s.lastTriggeredOn < :date)
            """)
    int claimTrigger(Long id, LocalDate date, int day, LocalTime startTime, int duration);
}
