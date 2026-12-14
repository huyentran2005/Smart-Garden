package com.smartgarden.backend.repository;

import com.smartgarden.backend.entity.Device;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.List;

public interface DeviceRepository extends JpaRepository<Device, String> {
	List<Device> findByOwnerIdOrderByDeviceId(Long ownerId);

	@Transactional
	@Modifying
	@Query(value = "INSERT INTO device (device_id, display_name, created_at, owner_id) VALUES (:id, :name, :createdAt, :ownerId) "
			+ "ON CONFLICT (device_id) DO NOTHING",
			nativeQuery = true)
	int insert(@Param("id") String id, @Param("name") String name, @Param("createdAt") Instant createdAt,
			@Param("ownerId") Long ownerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select d from Device d where d.deviceId = :id")
	Optional<Device> lockById(@Param("id") String id);
}
