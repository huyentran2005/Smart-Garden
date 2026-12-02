package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.WateringScheduleSkip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;

public interface WateringScheduleSkipRepository extends JpaRepository<WateringScheduleSkip, Long> {

    boolean existsByScheduleIdAndSkipDate(Long scheduleId, LocalDate skipDate);

    @Query("""
            SELECT skip FROM WateringScheduleSkip skip, WateringSchedule schedule
            WHERE schedule.id = skip.scheduleId AND schedule.zoneId = :zoneId AND skip.skipDate >= :from
            """)
    List<WateringScheduleSkip> findForZone(Long zoneId, LocalDate from);

    long deleteByScheduleIdAndSkipDate(Long scheduleId, LocalDate skipDate);

    @Modifying
    @Query("""
            DELETE FROM WateringScheduleSkip skip WHERE skip.skipDate < :date
            AND skip.scheduleId IN (SELECT s.id FROM WateringSchedule s WHERE s.zoneId = :zoneId)
            """)
    void deleteExpiredForZone(Long zoneId, LocalDate date);
}
