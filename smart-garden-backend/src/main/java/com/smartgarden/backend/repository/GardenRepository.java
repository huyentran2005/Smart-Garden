package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.Garden;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface GardenRepository extends JpaRepository<Garden, Long> {
	List<Garden> findByOwnerIdOrderByCreatedAtAscIdAsc(Long ownerId);

	Optional<Garden> findByIdAndOwnerId(Long id, Long ownerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select g from Garden g where g.id = :id and g.ownerId = :ownerId")
	Optional<Garden> lockOwned(Long id, Long ownerId);
}
