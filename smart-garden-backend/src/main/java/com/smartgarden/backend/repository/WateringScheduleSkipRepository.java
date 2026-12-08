package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.WateringScheduleSkip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

public interface WateringScheduleSkipRepository extends JpaRepository<WateringScheduleSkip, Long> {

	boolean existsByScheduleIdAndSkipDate(Long scheduleId, LocalDate skipDate);

	List<WateringScheduleSkip> findBySkipDateGreaterThanEqual(LocalDate date);

	@Transactional
	long deleteByScheduleIdAndSkipDate(Long scheduleId, LocalDate skipDate);

	@Transactional
	long deleteBySkipDateBefore(LocalDate date);
}
