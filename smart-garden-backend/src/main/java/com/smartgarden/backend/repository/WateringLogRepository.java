package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.WateringLog;
import com.smartgarden.backend.entity.WateringStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WateringLogRepository extends JpaRepository<WateringLog, Long> {

	Optional<WateringLog> findFirstByStatus(WateringStatus status);

	boolean existsByStatus(WateringStatus status);

	List<WateringLog> findByStartedAtGreaterThanEqualAndStartedAtLessThanAndStatusIn(
			Instant from, Instant to, Collection<WateringStatus> statuses);
}
